package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionTimeouts;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.collection.service.BiosCollectionEligibility;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishResetType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 요청된 수집을 시작한다. 펌웨어를 다시 확인하고 BMC 가 이 서버의 것인지 확인한 뒤 전원을 끈다.
 * 여기서 그만두는 경우에는 전원을 건드리기 전이라 곧바로 닫는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BeginCollectionStep implements CollectionStep {

    private final BiosCollectionEligibility eligibility;
    private final BmcIdentityProbe identityProbe;
    private final RedfishPowerService powerService;
    private final CollectionTimeouts timeouts;

    @Override
    public int order() {
        return 2;
    }

    @Override
    public boolean matches(CollectionContext context) {
        return context.collection().getStage() == BiosCollectionStage.REQUESTED;
    }

    @Override
    public void execute(CollectionContext context) {
        BiosCollection collection = context.collection();
        Optional<String> unusable = collection.getBios() == null
                ? Optional.of("펌웨어가 삭제됐습니다.")
                : eligibility.firmwareUsabilityBlock(context.server(), collection.getBios());
        if (unusable.isPresent()) {
            collection.fail(BiosCollectionFailure.FIRMWARE_UNUSABLE, unusable.get(), context.now());
            return;
        }
        boolean expired = timeouts.isExpired(collection.getWaitSince(), timeouts.returnLimit(), context.now());
        BmcIdentity identity = identityProbe.probe(context.provider(), context.target(),
                context.detail().getBoardSerial(), context.detail(), "collection");
        if (identity == BmcIdentity.MISMATCHED) {
            collection.fail(BiosCollectionFailure.BMC_IDENTITY_MISMATCH, null, context.now());
            return;
        }
        if (identity == BmcIdentity.UNREACHABLE) {
            failIfExpired(context, expired, BiosCollectionFailure.BMC_UNREACHABLE, null);
            return;
        }
        PowerControlResult off = powerService.reset(context.target(), RedfishResetType.FORCE_OFF);
        if (off.kind() == PowerControlResult.Kind.SENT) {
            collection.markPoweredOff(context.now());
            log.info("[collection] {} — 수집 착수, 전원 차단", context.server().getId());
            return;
        }
        failIfExpired(context, expired, BiosCollectionFailure.POWER_OFF_FAILED, off.message());
    }

    private static void failIfExpired(CollectionContext context, boolean expired, BiosCollectionFailure failure,
                                      String detail) {
        if (expired) {
            context.collection().fail(failure, detail, context.now());
        }
    }
}
