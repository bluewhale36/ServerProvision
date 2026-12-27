package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 집행이 원장에 남기는 방식(E2-2) — 여러 행이 같은 모양의 기록을 남기므로 그 조립을 한자리에 모은다.
 *
 * <p>사유 어휘를 나누는 것은 <b>운영자가 할 일이 다르기</b> 때문이다 — 파일을 볼지, 장비 상태를 볼지,
 * 네트워크를 볼지, 주소가 어긋난 원인을 급히 찾을지가 사유마다 갈린다. 어휘를 뭉치면 원장을 읽고도
 * 어디부터 봐야 할지 알 수 없다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlashLedger {

    /** 사유 어휘 — 작성과 판독이 이 상수들을 공유한다. */
    public static final String FLASH_COMPLETED = "flash-completed";
    public static final String FLASH_EXCEPTION = "flash-exception";
    /** 굽기 요청을 보냈는지, 받아들여졌는지 기록이 없다. 굽는 중일 수 있어 다시 보내지 않고 실패로 닫은 사유다. */
    public static final String FLASH_UNSETTLED = "flash-unsettled";
    public static final String FLASH_TIMEOUT = "flash-timeout";
    public static final String RETURN_TIMEOUT = "return-timeout";
    public static final String VERIFY_MISMATCH = "verify-mismatch";
    public static final String IDENTITY_MISMATCH = "bmc-identity-mismatch";
    public static final String BMC_UNREACHABLE = "bmc-unreachable";
    public static final String RESOLVE_SKIPPED = "resolve-skipped";
    /** 착수한 뒤, 건너뛸 수 없는 펌웨어를 구울 수 없게 됐다. 운영자가 볼 것은 장비가 아니라 펌웨어 자원과 BIOS 세팅 템플릿이다. */
    public static final String RESOLVE_BLOCKED = "resolve-blocked";
    /** 전원 차단 사건(E2-4 Q4) — 되돌릴 수 없는 일회 사건이라 원장에 남긴다. */
    public static final String POWER_OFF = "power-off";
    /** 전원 투입 사건(E2-4 Q4) — detail 에 무장(BootSourceOverride) 결과가 함께 실린다. */
    public static final String POWER_ON = "power-on";
    /** PXE 미도착 재무장 사건(HF17) — HF24 로 재무장을 없애 새로 쓰지 않는다. 이미 남은 과거 행을 phase 수준 사건으로 읽기 위해 둔다. */
    public static final String PXE_REARM = "pxe-rearm";
    /** 커서가 이 단계에 들어온 사건. 단계의 첫 줄이 되어 단계 머리의 시작 시각을 준다. */
    public static final String PHASE_ENTERED = "phase-enter";
    /** 자원 대기에 들어간 사건. 무엇이 없었는지를 문장으로 함께 적는다. */
    public static final String HOLD_ENTERED = "hold-enter";
    public static final String HOLD_RELEASED = "hold-release";
    /** 운영자가 재시도한 사건. 접촉 사건을 이번 시도의 것으로 가르는 경계가 된다. */
    public static final String RETRIED = "retry";
    /** 구운 버전을 다시 읽어 목표와 같음을 확인한 사건. 이 줄이 단계의 끝 시각이 된다. */
    public static final String VERIFIED = "verify-completed";
    public static final String BMC_LOST = "bmc-lost";
    public static final String BMC_RECOVERED = "bmc-recovered";

    /** 전원을 켠 사건의 사유인가. 복귀 대기의 기점이 된다. 옛 재무장 기록도 전원을 켠 사건으로 읽는다. */
    public static boolean isPowerOnEvent(String reason) {
        return POWER_ON.equals(reason) || PXE_REARM.equals(reason);
    }

    /** 연결이 끊긴 채인지 가릴 때 보는 사유인가. 단절과 복구, 그리고 시도의 경계인 재시도다. */
    public static boolean isContactMark(String reason) {
        return BMC_LOST.equals(reason) || BMC_RECOVERED.equals(reason) || RETRIED.equals(reason);
    }

    /** 이 사유가 축의 결과인가, 아니면 phase 수준 사건인가. 사건의 목록은 {@link FlashEvent} 가 든다. */
    public static boolean isPhaseLevel(String reason) {
        return FlashEvent.of(reason).isPresent();
    }

    /**
     * 그 펌웨어의 종결 행. 성공, 건너뜀, 실패 어느 것이든 처리됐다는 뜻이고 굽기 행은 그 펌웨어를 다시 굽지 않는다.
     * 단계 수준 사건 행(전원, 복귀 시한 등)은 펌웨어의 결과가 아니므로 뺀다. 빼지 않으면 전원 차단 행이 첫 펌웨어를
     * 처리된 것으로 만들어 굽기를 건너뛴다.
     */
    public static Optional<ProvisioningHistory> closedRowOf(List<ProvisioningHistory> history, FirmwareAxis axis) {
        return history.stream()
                .filter(row -> row.getStepCode() == axis.getStep())
                .filter(row -> row.getStatus() != ProvisioningStatus.RUNNING)
                .filter(row -> !isPhaseLevel(row.flashFailureReason()))
                .max(Comparator.comparing(ProvisioningHistory::getFinishedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())));
    }

    /** 이미 처리되어 다시 굽지 않을 펌웨어들. 착수 전 등급이 이것을 빼고 매겨진다(HF70). */
    public static Set<FirmwareAxis> settledAxesOf(List<ProvisioningHistory> history) {
        return Arrays.stream(FirmwareAxis.values())
                .filter(axis -> closedRowOf(history, axis).isPresent())
                .collect(Collectors.toUnmodifiableSet());
    }

    private final ProvisioningHistoryRecorder recorder;

    /**
     * 굽기 시작 기록을 연다. 무엇을 굽는지를 적는다. 굽기 요청은 이 기록이 커밋된 뒤에 나간다.
     * 작업 경로는 요청이 받아들여진 뒤 {@link ProvisioningHistory#assignFlashTask} 로 적는다.
     */
    public ProvisioningHistory openFlash(GuestServer server, FirmwareAxis axis, AxisResolution decided,
                                         LocalDateTime now) {
        return recorder.openRunning(server, axis.getStep(), now,
                ProvisioningHistory.flashTargetMeta(decided.resourceName(), decided.display(),
                        decided.firmwareId(), null));
    }

    /**
     * 전원 사건의 단발 기록(E2-4 Q4) — 커서 축 step 자리에 남고 사유 코드가 구분한다. 축 결과가
     * 아니므로 {@link #isPhaseLevel} 이 가린다. detail 에는 전원 결과 메시지가 실린다.
     */
    public void instantPower(GuestServer server, com.example.serverprovision.execution.enums.ProvisioningPhaseStep step,
                             String reason, String detail, LocalDateTime now) {
        recorder.recordInstant(server, step, ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(reason, detail), now);
    }

    /** 그 자리에서 닫히는 사건 한 줄. 커서의 세부 단계 자리에 남고 사유 코드가 어떤 사건인지 가른다. */
    public void event(GuestServer server, ProvisioningProgress progress, FlashEvent event, String detail,
                      LocalDateTime now) {
        recorder.recordInstant(server, progress.getCurrentStep(), ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(event.getOrigin(), detail), now);
    }

    /** 굽지 않고 지나가는 축 — 그 사실만 남긴다. */
    public void skipAxis(GuestServer server, FirmwareAxis axis, String why, LocalDateTime now) {
        recorder.recordInstant(server, axis.getStep(), ProvisioningStatus.SKIPPED,
                ProvisioningHistory.flashOutcomeMeta(RESOLVE_SKIPPED, why), now);
    }

    /**
     * 열린 굽기 행을 결과로 닫는다 — 목표와 Task 경로는 <b>지우지 않고 함께 남긴다.</b> 재부팅 뒤
     * 반영 확인이 대조할 기준이 그 기록이기 때문이다(D-4).
     */
    public void close(ProvisioningHistory row, ProvisioningStatus status, String reason,
                      String detail, LocalDateTime now) {
        row.closeFlash(status, reason, detail, now);
    }

    /** 열어 둔 굽기 기록을 실패로 닫고 프로비저닝을 실패로 돌린다. 무엇을 구우려 했는지는 기록에 남는다. */
    public void failFlash(ProvisioningHistory row, ProvisioningProgress progress, String reason,
                          String detail, LocalDateTime now) {
        close(row, ProvisioningStatus.FAILED, reason, detail, now);
        markFailed(row.getGuestServer(), progress, row.getStepCode(), reason, detail, now);
    }

    /**
     * 커서 자리에 실패를 적는다 — phase 이름으로 된 원장 행은 만들 수 없고(step enum 에 그 상수가 없다),
     * "실패 지점 = 커서" 라는 규약이 이미 있다(ES-2 D-5). 재시도 차단도 커서를 사실로 쓴다.
     */
    public void failAtCursor(GuestServer server, ProvisioningProgress progress,
                             String reason, String detail, LocalDateTime now) {
        recorder.recordInstant(server, progress.getCurrentStep(), ProvisioningStatus.FAILED,
                ProvisioningHistory.flashOutcomeMeta(reason, detail), now);
        markFailed(server, progress, progress.getCurrentStep(), reason, detail, now);
    }

    /** 커서 자리에 실패를 적으면서 그 실패가 닫은 대기를 함께 적는다. 같은 사유가 여러 대기에서 나는 실패에 쓴다. */
    public void failWait(GuestServer server, ProvisioningProgress progress, FlashWaitKind closedWait,
                         String reason, String detail, LocalDateTime now) {
        recorder.recordInstant(server, progress.getCurrentStep(), ProvisioningStatus.FAILED,
                ProvisioningHistory.flashOutcomeMeta(reason, detail, closedWait), now);
        markFailed(server, progress, progress.getCurrentStep(), reason, detail, now);
    }

    /** 그 축 자리에 실패를 적는다. */
    public void failAxis(GuestServer server, ProvisioningProgress progress, FirmwareAxis axis,
                         String reason, String detail, LocalDateTime now) {
        recorder.recordInstant(server, axis.getStep(), ProvisioningStatus.FAILED,
                ProvisioningHistory.flashOutcomeMeta(reason, detail), now);
        markFailed(server, progress, axis.getStep(), reason, detail, now);
    }

    /** 펌웨어 업데이트의 실패 전환이 모두 지나는 자리. 앱 로그만 보는 사람도 어느 단계가 왜 멈췄는지 알도록 여기서 한 줄을 남긴다. */
    private void markFailed(GuestServer server, ProvisioningProgress progress, ProvisioningPhaseStep step,
                            String reason, String detail, LocalDateTime now) {
        progress.markFailed(now);
        log.warn("[flash] {} — 실패 전환 : step={}, reason={}, detail={}", server.getId(), step, reason, detail);
    }

    /** 굽기 기록이 아닌 행에 적혔을 때 이어 갈 수 있는 사유. 굽기 전이나 다 구운 뒤에 그 자리에서 적는 행의 것이다. */
    private static final Set<String> RESUMABLE_REASONS =
            Set.of(RETURN_TIMEOUT, IDENTITY_MISMATCH, BMC_UNREACHABLE, ProvisioningHistory.OPERATOR_ORIGIN);

    /**
     * 실패 행이 재시도에 대해 어떤 종류인가. 같은 사유 코드가 굽기 전과 굽는 중에 함께 쓰이므로 행이 굽기 기록인지를 먼저 본다.
     * 굽기 기록의 실패는 요청이 거절되어 작업 경로가 없는 것만 굽지 못한 실패이고, 나머지는 굽는 중의 실패다.
     */
    public static FirmwareFailureKind failureKindOf(ProvisioningHistory row) {
        String reason = row.flashFailureReason();
        if (row.isFlashRecord()) {
            return FLASH_EXCEPTION.equals(reason) && !row.hasFlashTask()
                    ? FirmwareFailureKind.NOT_FLASHED : FirmwareFailureKind.FLASH_UNCERTAIN;
        }
        if (RESOLVE_BLOCKED.equals(reason)) {
            return FirmwareFailureKind.NOT_FLASHED;
        }
        boolean resumable = row.isHoldTtlOrigin() || (reason != null && RESUMABLE_REASONS.contains(reason));
        return resumable ? FirmwareFailureKind.RESUMABLE : FirmwareFailureKind.FLASH_UNCERTAIN;
    }
}
