package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionTimeouts;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashTaskState;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 굽는 중인 수집의 BMC 작업을 확인한다. 작업 경로가 없으면 요청의 결과를 모르는 것이라 다시 보내지 않고
 * 굽기 시한까지 기다린 뒤 실패로 닫는다. BMC 가 굽는 중일 수 있어 그동안 서버의 잠금을 유지해야 하기 때문이다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PollCollectionFlashStep implements CollectionStep {

    private final CollectionTimeouts timeouts;
    private final FirmwareImageTokenRegistry tokenRegistry;

    @Override
    public int order() {
        return 1;
    }

    @Override
    public boolean matches(CollectionContext context) {
        return context.collection().getStage() == BiosCollectionStage.FLASHING;
    }

    @Override
    public void execute(CollectionContext context) {
        BiosCollection collection = context.collection();
        boolean expired = timeouts.isExpired(collection.getFlashStartedAt(), timeouts.flashLimit(), context.now());
        String taskPath = collection.getFlashTaskPath();
        if (taskPath == null || taskPath.isBlank()) {
            if (expired) {
                closeAsFailed(context, BiosCollectionFailure.FLASH_UNSETTLED, null);
            }
            return;
        }
        FlashTaskState state = context.provider().pollTask(context.target(), taskPath);
        if (state.isTerminal() && state.getTerminalStatus() != ProvisioningStatus.FAILED) {
            tokenRegistry.revoke(context.server().getId(), FirmwareAxis.BIOS);
            collection.markFlashFinished(context.now());
            log.info("[collection] {} — BIOS 굽기 마침", context.server().getId());
            return;
        }
        if (state.isTerminal()) {
            closeAsFailed(context, BiosCollectionFailure.FLASH_FAILED, null);
        } else if (expired) {
            closeAsFailed(context, BiosCollectionFailure.FLASH_TIMEOUT, null);
        }
    }

    private void closeAsFailed(CollectionContext context, BiosCollectionFailure failure, String detail) {
        tokenRegistry.revoke(context.server().getId(), FirmwareAxis.BIOS);
        context.collection().fail(failure, detail, context.now());
        log.warn("[collection] {} — 굽는 도중 실패 : {}", context.server().getId(), failure);
    }
}
