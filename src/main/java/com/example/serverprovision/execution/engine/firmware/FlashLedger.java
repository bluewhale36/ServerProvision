package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 집행이 원장에 남기는 방식(E2-2) — 여러 행이 같은 모양의 기록을 남기므로 그 조립을 한자리에 모은다.
 *
 * <p>사유 어휘를 나누는 것은 <b>운영자가 할 일이 다르기</b> 때문이다 — 파일을 볼지, 장비 상태를 볼지,
 * 네트워크를 볼지, 주소가 어긋난 원인을 급히 찾을지가 사유마다 갈린다. 어휘를 뭉치면 원장을 읽고도
 * 어디부터 봐야 할지 알 수 없다.</p>
 */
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

    /**
     * BIOS 나 BMC 한쪽 굽기의 결과가 아니라 <b>단계 전체에서 일어난 사건</b>의 사유들. 기록은 실패 지점이 커서라는 규약에 따라
     * 커서 step 자리에 남지만 그쪽 굽기의 결과는 아니다. 전원 사건과, 굽기를 시작하기 전의 실패인 자원 대기 시한 만료가 여기 든다.
     * 이 목록에 없으면 화면이 그쪽 굽기를 실패로 보이고, 처리 판정({@code FlashContext.closedRowOf})이 그쪽을 끝난 것으로 읽어
     * 재시도한 뒤 굽지 않는다.
     */
    private static final java.util.Set<String> PHASE_LEVEL_REASONS = java.util.Set.of(RETURN_TIMEOUT, IDENTITY_MISMATCH,
            BMC_UNREACHABLE, POWER_OFF, POWER_ON, PXE_REARM, ProvisioningHistory.HOLD_TTL_ORIGIN);

    /** 이 사유가 축의 결과인가, 아니면 phase 수준 사건인가. */
    public static boolean isPhaseLevel(String reason) {
        return reason != null && PHASE_LEVEL_REASONS.contains(reason);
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
        progress.markFailed(now);
    }

    /**
     * 커서 자리에 실패를 적는다 — phase 이름으로 된 원장 행은 만들 수 없고(step enum 에 그 상수가 없다),
     * "실패 지점 = 커서" 라는 규약이 이미 있다(ES-2 D-5). 재시도 차단도 커서를 사실로 쓴다.
     */
    public void failAtCursor(GuestServer server, ProvisioningProgress progress,
                             String reason, String detail, LocalDateTime now) {
        recorder.recordInstant(server, progress.getCurrentStep(), ProvisioningStatus.FAILED,
                ProvisioningHistory.flashOutcomeMeta(reason, detail), now);
        progress.markFailed(now);
    }

    /** 그 축 자리에 실패를 적는다. */
    public void failAxis(GuestServer server, ProvisioningProgress progress, FirmwareAxis axis,
                         String reason, String detail, LocalDateTime now) {
        recorder.recordInstant(server, axis.getStep(), ProvisioningStatus.FAILED,
                ProvisioningHistory.flashOutcomeMeta(reason, detail), now);
        progress.markFailed(now);
    }

    /** 굽기 기록이 아닌 행에 적혔을 때 이어 갈 수 있는 사유. 굽기 전이나 다 구운 뒤에 그 자리에서 적는 행의 것이다. */
    private static final java.util.Set<String> RESUMABLE_REASONS =
            java.util.Set.of(RETURN_TIMEOUT, IDENTITY_MISMATCH, BMC_UNREACHABLE);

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
