package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionIdentity;
import com.example.serverprovision.execution.collection.engine.CollectionFlashStartRecordedEvent;
import com.example.serverprovision.execution.collection.engine.CollectionTimeouts;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.collection.spi.BiosCollectionImagePort;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * 전원이 꺼진 것을 읽은 뒤 굽기 시작을 적는다. 굽기 요청은 이 주기가 커밋된 뒤에 나간다.
 * 굽기는 되돌릴 수 없으므로 시작을 적는 이 주기에 BMC 신원을 다시 대조한다. 전원을 끈 주기의 대조에 기대지 않는다.
 * 여기서 그만두는 경우에는 전원을 이미 껐으므로 되돌린 뒤 닫게 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StartCollectionFlashStep implements CollectionStep {

    private final CollectionIdentity identity;
    private final RedfishPowerService powerService;
    private final BiosCollectionImagePort imagePort;
    private final CollectionTimeouts timeouts;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public int order() {
        return 3;
    }

    @Override
    public boolean matches(CollectionContext context) {
        return context.collection().getStage() == BiosCollectionStage.POWERED_OFF;
    }

    @Override
    public void execute(CollectionContext context) {
        BiosCollection collection = context.collection();
        BmcIdentity bmc = identity.of(context);
        if (bmc != BmcIdentity.MATCHED) {
            leaveUnstarted(context, bmc);
            return;
        }
        if (powerService.powerState(context.target()).powerState() != RedfishPowerState.OFF) {
            abortIfExpired(context, BiosCollectionFailure.POWER_OFF_FAILED);
            return;
        }
        recordStart(context);
    }

    /** 신원이 맞지 않으면 굽지 않는다. 다른 장비가 답했으면 곧바로 그만두고, 그 밖에는 시한까지 다시 본다. */
    private void leaveUnstarted(CollectionContext context, BmcIdentity bmc) {
        if (bmc == BmcIdentity.MISMATCHED) {
            context.collection().abort(BiosCollectionFailure.BMC_IDENTITY_MISMATCH, null, context.now());
            return;
        }
        abortIfExpired(context, BiosCollectionFailure.BMC_UNREACHABLE);
    }

    private void abortIfExpired(CollectionContext context, BiosCollectionFailure failure) {
        BiosCollection collection = context.collection();
        if (timeouts.isExpired(collection.getWaitSince(), timeouts.powerOffConfirm(), context.now())) {
            collection.abort(failure, null, context.now());
        }
    }

    private void recordStart(CollectionContext context) {
        BiosCollection collection = context.collection();
        AxisResolution image = collection.getBios() == null ? null
                : imagePort.resolve(collection.getBios().getId(), context.detail().getBoardModel().getId());
        if (image == null || !image.isSelected()) {
            collection.abort(BiosCollectionFailure.FIRMWARE_UNUSABLE, null, context.now());
            return;
        }
        collection.markFlashStarted(context.now());
        eventPublisher.publishEvent(new CollectionFlashStartRecordedEvent(collection.getId(), context.server().getId(),
                context.provider(), context.target(), Path.of(image.imagePath()), image.display()));
        log.info("[collection] {} — BIOS 굽기 시작 : {}", context.server().getId(), image.display());
    }
}
