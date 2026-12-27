package com.example.serverprovision.execution.engine.firmware.step;

import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.firmware.FlashRequestConfirmation;
import com.example.serverprovision.execution.engine.firmware.FlashRequestInDoubt;
import com.example.serverprovision.execution.engine.firmware.FlashRequestVerdict;
import com.example.serverprovision.execution.engine.firmware.FlashTaskState;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 2행 — 진행 중인 굽기의 상태를 읽는다(E2-2 §5).
 *
 * <p><b>가장 위에 두는 데는 이유가 둘</b> 있다. 아래에 두면 한 축의 Task 가 떠 있는 상태에서 다음 축의
 * 굽기를 동시에 걸게 되고, 준비도 판정보다 아래에 두면 집행 도중 자원이 무너졌을 때 워커가 그 게스트를
 * 통째로 건너뛰어 굽는 중인 Task 를 아무도 보지 않게 된다.</p>
 *
 * <p>이것은 진행 관측이라 신원 확인을 앞세우지 않는다 — 잘못된 대상이면 그 Task 가 없거나 다른 것이
 * 나오고, 어느 쪽이든 다음 확인 지점이 잡는다.</p>
 *
 * <p>열린 굽기 기록에 작업 경로가 없으면 요청의 결과를 모르는 기록이다. 다시 보내지 않고 {@link FlashRequestConfirmation} 의
 * 판정을 주기마다 받는다. BMC 가 굽는 중이면 그 작업 경로를 적어 이어 읽는다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PollFlashTaskStep implements FlashStep {

    private final FlashTimeoutPolicy timeoutPolicy;
    private final FlashLedger ledger;
    private final com.example.serverprovision.execution.service.FirmwareImageTokenRegistry tokenRegistry;
    private final com.example.serverprovision.execution.engine.WorkerObservations observations;
    private final com.example.serverprovision.execution.engine.firmware.FlashProgressBoard progressBoard;
    private final FlashRequestConfirmation confirmation;
    private final com.example.serverprovision.execution.engine.firmware.BmcContactJournal contactJournal;

    @Override
    public int order() {
        return 2;
    }

    @Override
    public boolean matches(FlashContext context) {
        return openAxis(context).isPresent();
    }

    @Override
    public void execute(FlashContext context) {
        FirmwareAxis axis = openAxis(context).orElseThrow();
        ProvisioningHistory row = context.openRowOf(axis).orElseThrow();
        String taskPath = row.flashTaskPath();
        if (taskPath == null || taskPath.isBlank()) {
            confirmation.judge(new FlashRequestInDoubt(context.provider(), context.target(), context.server().getId(),
                    axis, row.getStartedAt(), timeoutPolicy.limitFor(axis), context.now()),
                    new UnsettledRowVerdict(context, axis, row));
            return;
        }

        FlashTaskState state = context.provider().pollTask(context.target(), taskPath);
        // 아직 굽는 중이거나 BMC 가 재기동 중이면 시한이 그 창을 덮는다. 시한이 지난 주기는 이 기록을 실패로 닫는다.
        java.time.Duration limit = timeoutPolicy.limitFor(axis);
        boolean expired = !state.isTerminal() && timeoutPolicy.isExpired(row.getStartedAt(), limit, context.now());
        if (expired) {
            contactJournal.recordClosing(context, state.getContactEffect());
        } else {
            contactJournal.record(context, state.getContactEffect());
        }
        // 관측값은 저장하지 않는다(E2-4 Q2) — 마지막 관측만 인메모리에 남겨 화면이 "돌고 있음" 을 안다.
        // 굽는 중이면 AMI 확장의 진행률(FlashPercentage)을 같은 줄에 붙인다(2026-09-17) — 화면의 하트비트가 "BIOS 37%" 를 보인다.
        String note = "BMC Task 확인: " + state.getUserDetail();
        if (!state.isTerminal()) {
            java.util.Optional<com.example.serverprovision.execution.engine.firmware.FlashProgress> progress =
                    context.provider().pollProgress(context.target());
            progress.ifPresent(p -> progressBoard.note(context.server().getId(), p));   // 축 줄의 막대 · 퍼센트 재료
            note += progress.map(p -> ", " + p.summary(axis.label())).orElse("");
        } else {
            progressBoard.clear(context.server().getId());
        }
        observations.note(context.server().getId(), note, context.now());
        if (state.isTerminal()) {
            // 굽기가 끝났으니 파일을 더 열어 둘 이유가 없다(CP5 F-3).
            tokenRegistry.revoke(context.server().getId(), axis);
            if (state.getTerminalStatus() == ProvisioningStatus.FAILED) {
                ledger.failFlash(row, context.progress(), state.getReasonCode(), state.getUserDetail(), context.now());
            } else {
                ledger.close(row, state.getTerminalStatus(), state.getReasonCode(), state.getUserDetail(), context.now());
            }
            return;
        }
        if (expired) {
            tokenRegistry.revoke(context.server().getId(), axis);
            // 화면의 사유는 시한을 말하지 않는다(S22-3 사용자 판정, SD-074). 시한의 값은 이 로그가 남긴다.
            log.warn("[flash] {} — {} 굽기 시한 만료 : 시한 {}분, 시작 {}", context.server().getId(), axis.label(),
                    limit.toMinutes(), row.getStartedAt());
            ledger.failFlash(row, context.progress(), state.getReasonCode(),
                    "펌웨어 업데이트가 실패했습니다.", context.now());
        }
    }

    /**
     * 작업 경로 없이 열린 굽기 기록에 판정을 적는다. 요청의 응답을 받지 못했거나, 보내다 앱이 멈췄거나, 결과를 적는 저장이 실패한 기록이다.
     * 닫지 않는 판정은 기록을 열어 둔다. 곧바로 실패로 닫으면 굽는 창의 잠금이 풀려 굽는 중일 수 있는 서버의 전원을
     * 운영자가 켤 수 있다.
     */
    @RequiredArgsConstructor
    private final class UnsettledRowVerdict implements FlashRequestVerdict {

        private final FlashContext context;
        private final FirmwareAxis axis;
        private final ProvisioningHistory row;

        @Override
        public void observed(com.example.serverprovision.execution.engine.firmware.FlashTaskLookup lookup) {
            contactJournal.record(context, lookup.contactEffect());
        }

        @Override
        public void resumeWith(String taskPath) {
            if (!row.assignFlashTask(taskPath)) {
                throw new IllegalStateException("열린 굽기 시작 기록이 아니라 찾은 작업 경로를 적지 못했다: " + row.getId());
            }
            log.info("[flash] {} — {} 굽기 요청의 응답은 없었지만 BMC 가 굽는 중이다. 이어 읽는다 : {}",
                    context.server().getId(), axis.label(), taskPath);
        }

        @Override
        public void notStarted() {
            log.warn("[flash] {} — {} 굽기 요청의 응답 없음, BMC 에 진행 중인 Task 가 없고 이미지를 당겨 가지 않았다. 실패 전환",
                    context.server().getId(), axis.label());
            ledger.failFlash(row, context.progress(), FlashLedger.FLASH_EXCEPTION,
                    "굽기 요청의 응답을 받지 못했고 BMC 가 굽기를 시작하지 않았습니다.", context.now());
        }

        @Override
        public void unsettled() {
            tokenRegistry.revoke(context.server().getId(), axis);
            log.warn("[flash] {} — {} 굽기 요청의 결과 없음, 실패 전환 : 시한 {}분, 기록 시작 {}", context.server().getId(),
                    axis.label(), timeoutPolicy.limitFor(axis).toMinutes(), row.getStartedAt());
            ledger.failFlash(row, context.progress(), FlashLedger.FLASH_UNSETTLED,
                    "굽기 요청이 BMC 에 전달됐는지 확인하지 못했습니다. BMC 가 아직 굽는 중일 수 있으므로 BMC 에서 굽기가 끝났는지 먼저 확인해야 합니다.", context.now());
        }

        @Override
        public void keepWaiting() {
            observations.note(context.server().getId(), "BMC 가 굽기를 시작했는지 확인하고 있습니다.", context.now());
            log.debug("[flash] {} — {} 굽기 요청의 결과 없음, 다시 보내지 않고 기다린다", context.server().getId(), axis.label());
        }
    }

    /** 굽기 기록이 열려 있는 펌웨어. 한 번에 하나만 굽는다. */
    private static Optional<FirmwareAxis> openAxis(FlashContext context) {
        return java.util.Arrays.stream(FirmwareAxis.values())
                .filter(axis -> context.openRowOf(axis).isPresent())
                .findFirst();
    }
}
