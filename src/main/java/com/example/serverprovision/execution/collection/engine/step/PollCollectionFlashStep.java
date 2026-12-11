package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionTimeouts;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashRequestConfirmation;
import com.example.serverprovision.execution.engine.firmware.FlashRequestInDoubt;
import com.example.serverprovision.execution.engine.firmware.FlashRequestVerdict;
import com.example.serverprovision.execution.engine.firmware.FlashTaskState;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 굽는 중인 수집의 BMC 작업을 확인한다. 작업 경로가 없으면 요청의 결과를 모르는 것이라 다시 보내지 않고
 * {@link FlashRequestConfirmation} 의 판정을 주기마다 받는다. BMC 가 굽는 중일 수 있는 동안에는 서버의 잠금을 유지한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PollCollectionFlashStep implements CollectionStep {

    private final CollectionTimeouts timeouts;
    private final FirmwareImageTokenRegistry tokenRegistry;
    private final FlashRequestConfirmation confirmation;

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
        String taskPath = collection.getFlashTaskPath();
        if (taskPath == null || taskPath.isBlank()) {
            confirmation.judge(new FlashRequestInDoubt(context.provider(), context.target(), context.server().getId(),
                    FirmwareAxis.BIOS, collection.getFlashStartedAt(), timeouts.flashLimit(), context.now()),
                    new UnsettledCollectionVerdict(context));
            return;
        }
        FlashTaskState state = context.provider().pollTask(context.target(), taskPath);
        if (state.isTerminal() && state.getTerminalStatus() != ProvisioningStatus.FAILED) {
            tokenRegistry.revoke(context.server().getId(), FirmwareAxis.BIOS);
            collection.markFlashFinished(context.now());
            log.info("[collection] {} — BIOS 굽기 마침", context.server().getId());
            return;
        }
        boolean expired = timeouts.isExpired(collection.getFlashStartedAt(), timeouts.flashLimit(), context.now());
        if (state.isTerminal()) {
            closeAsFailed(context, BiosCollectionFailure.FLASH_FAILED);
        } else if (expired) {
            closeAsFailed(context, BiosCollectionFailure.FLASH_TIMEOUT);
        }
    }

    private void closeAsFailed(CollectionContext context, BiosCollectionFailure failure) {
        tokenRegistry.revoke(context.server().getId(), FirmwareAxis.BIOS);
        context.collection().fail(failure, null, context.now());
        log.warn("[collection] {} — 굽는 도중 실패 : {}", context.server().getId(), failure);
    }

    /**
     * 작업 경로 없이 굽는 중으로 남은 수집에 판정을 적는다.
     * 굽기를 시작하지 않았다는 판정은 꺼 둔 전원을 되돌리게 하므로, 그 판정의 조건은 판정 부품이 엄격하게 본다.
     */
    @RequiredArgsConstructor
    private final class UnsettledCollectionVerdict implements FlashRequestVerdict {

        private final CollectionContext context;

        @Override
        public void resumeWith(String taskPath) {
            if (!context.collection().assignFlashTask(taskPath)) {
                throw new IllegalStateException("굽는 중인 수집이 아니라 찾은 작업 경로를 적지 못했다: "
                        + context.collection().getId());
            }
            log.info("[collection] {} — 굽기 요청의 응답은 없었지만 BMC 가 굽는 중이다. 이어 읽는다 : {}",
                    context.server().getId(), taskPath);
        }

        @Override
        public void notStarted() {
            context.collection().abort(BiosCollectionFailure.FLASH_NOT_STARTED, null, context.now());
            log.warn("[collection] {} — 굽기 요청의 응답 없음, BMC 에 진행 중인 Task 가 없고 이미지를 당겨 가지 않았다. 전원을 되돌린다",
                    context.server().getId());
        }

        @Override
        public void unsettled() {
            closeAsFailed(context, BiosCollectionFailure.FLASH_UNSETTLED);
        }

        @Override
        public void keepWaiting() {
            log.debug("[collection] {} — 굽기 요청의 결과 없음, 다시 보내지 않고 기다린다", context.server().getId());
        }
    }
}
