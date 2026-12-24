package com.example.serverprovision.execution.engine.firmware.step;

import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.firmware.BmcContactBoard;
import com.example.serverprovision.execution.engine.firmware.BmcContactEffect;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.FlashWaitKind;
import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningMotion;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.global.redfish.RedfishTarget;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 한 게스트의 이번 주기 상태 묶음(E2-2) — {@link FlashStep} 들이 판정과 수행에 쓰는 사실을 모아 든다.
 *
 * <p>협력자(저장소 · Redfish · 정책)는 여기 담지 않는다. 그것은 각 step 이 빈으로 주입받는 것이고,
 * 이 객체가 나르는 것은 <b>지금 이 게스트가 어떤 상태인가</b> 뿐이다. 둘을 섞으면 판정 테스트에서
 * 쓰지도 않을 협력자를 매번 만들어야 한다.</p>
 *
 * <p>원장에서 축 상태를 되짚는 조회가 여러 step 에 흩어지지 않도록 여기 모았다 — 진행 상태를 담는
 * 컬럼을 따로 두지 않고 원장으로만 복원한다는 결정(D-4)이 이 자리에 실려 있다.</p>
 */
public record FlashContext(
        GuestServer server,
        ProvisioningProgress progress,
        GuestServerDetail detail,
        List<ProvisioningHistory> history,
        FirmwareResolution resolution,
        FirmwareUpdateProvider provider,
        LocalDateTime now
) {

    /** 이 흐름으로 다룰 수 있는 게스트인가(D-6) — 지원하는 provider 가 없으면 집행 자체를 시작하지 않는다. */
    public boolean supported() {
        return provider != null;
    }

    /** 아직 집행에 착수하지 않았다 — 준비도 판정이 의미를 갖는 유일한 구간이다. */
    public boolean beforeStart() {
        return progress.getMotion() == ProvisioningMotion.AWAITING_BOOT;
    }

    /**
     * 착수 전인데 굽기를 시작할 수 없는 상태인가. 워커는 착수하지 않고 BMC 도 부르지 않으며 결손 사다리만 집행한다.
     * 워커의 건너뜀과 화면의 대기 표시가 함께 읽는다.
     */
    public boolean blockedBeforeStart() {
        return beforeStart() && (!supported() || resolution == null || resolution.grade() == ReadinessGrade.BLOCKED);
    }

    /** 착수 전(부팅 대기)이고 자원이 막힌 상태인가. 워커의 다음 주기에 대기로 들어갈 서버다. 대기 중에는 거짓이다. 화면이 구간 문구를 고를 때 쓴다. */
    public boolean awaitingResources() {
        return beforeStart() && resolution != null && resolution.grade() == ReadinessGrade.BLOCKED;
    }

    /** BMC 를 굽는 중이거나 구운 직후인가. 이 동안 BMC 가 답하지 않는 것은 재기동이라 정상이다. 건너뛴 기록은 세지 않는다. */
    public boolean bmcRebootExpected(Duration grace) {
        return flashRowOf(FirmwareAxis.BMC)
                .map(row -> row.getFinishedAt() == null || !row.getFinishedAt().plus(grace).isBefore(now))
                .orElse(false);
    }

    /**
     * BMC 굽기가 끝났다고 판정한 뒤의 재기동 여유 안인가. 굽는 중인 기록과 요청이 닿았는지 모르는 기록(작업 경로 없음)은 세지 않는다.
     * 원장의 단절 줄과 화면이 재기동이라고 말할지를 고를 때 쓴다. 굽는 중에 끊긴 것은 재기동인지 알 수 없어 '구운 뒤' 라고 적지 않는다.
     */
    public boolean bmcRebootingAfterFlash(Duration grace) {
        return flashRowOf(FirmwareAxis.BMC)
                .filter(ProvisioningHistory::hasFlashTask)
                .map(ProvisioningHistory::getFinishedAt)
                .filter(finishedAt -> !finishedAt.plus(grace).isBefore(now))
                .isPresent();
    }

    /** 이번 주기에 BMC 를 불러 본 결과를 지금 대기의 기점에 묶어 기록판에 적는다. 전이 시각을 바꾸기 전에 부른다. */
    public void recordContact(BmcContactBoard board, BmcContactEffect effect) {
        board.record(server.getId(), effect, progress.getLastTransitionAt(), now);
    }

    /** 이번 시도에서 BMC 연결이 끊긴 채인가. 재시도 줄과 접촉 사건 줄 가운데 마지막이 단절이면 참이다. 재시도하면 새 시도라 다시 본다. */
    public boolean contactLost() {
        return history.stream()
                .map(ProvisioningHistory::flashFailureReason)
                .filter(FlashLedger::isContactMark)
                .reduce((earlier, later) -> later)
                .filter(FlashLedger.BMC_LOST::equals)
                .isPresent();
    }

    /** 지금 신원 확인이 실패하면 닫히는 대기. 착수 전이면 첫 신원 확인이고 그 뒤는 재확인이다. */
    public FlashWaitKind identityWait() {
        return beforeStart() ? FlashWaitKind.BMC_FIRST_CONTACT : FlashWaitKind.BMC_RECONTACT;
    }

    /** 결손 대기 중인 게스트인가. 대기를 풀고 시한을 재는 일은 게이트의 사다리가 하고, 워커와 부팅 요청이 그것을 부른다. */
    public boolean holding() {
        return progress.isHolding();
    }

    /** 실행 창 안인가 — 회수 · 미개시 · 실패 · 종단은 집행 대상이 아니다. */
    public boolean inExecutionWindow() {
        return server.getDecommissionedAt() == null
                && progress.isStarted() && !progress.isFailed() && !progress.isCompleted();
    }

    public RedfishTarget target() {
        return new RedfishTarget(detail == null || detail.getBmcIp() == null ? null : detail.getBmcIp().value(),
                detail == null ? null : detail.getBoardSerial());
    }

    public AxisResolution resolutionOf(FirmwareAxis axis) {
        return resolution == null ? null : axis.resolutionOf(resolution);
    }

    /** 그 펌웨어의 열린 굽기 기록. 작업 경로가 적혀 있으면 굽는 중이고, 없으면 굽기 요청의 결과를 아직 모른다. */
    public Optional<ProvisioningHistory> openRowOf(FirmwareAxis axis) {
        return history.stream()
                .filter(row -> row.getStepCode() == axis.getStep())
                .filter(ProvisioningHistory::isOpen)
                .max(Comparator.comparing(ProvisioningHistory::getStartedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())));
    }

    /**
     * 그 축의 종결 행 — 성공 · 건너뜀 · 실패 어느 것이든 "이 축은 처리됐다" 는 뜻이다.
     * phase 수준 사건 행(복귀 시한 · 전원 사건 등, E2-4)은 축의 결과가 아니므로 제외한다 —
     * 빼지 않으면 전원 차단 행이 첫 축을 "처리됨" 으로 둔갑시켜 굽기를 건너뛴다.
     */
    public Optional<ProvisioningHistory> closedRowOf(FirmwareAxis axis) {
        return history.stream()
                .filter(row -> row.getStepCode() == axis.getStep())
                .filter(row -> row.getStatus() != ProvisioningStatus.RUNNING)
                .filter(row -> !FlashLedger.isPhaseLevel(row.flashFailureReason()))
                .max(Comparator.comparing(ProvisioningHistory::getFinishedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())));
    }

    /** 아직 손대지 않은 첫 축 — 없으면 모든 축이 끝났다. */
    public Optional<FirmwareAxis> nextUntouchedAxis() {
        for (FirmwareAxis axis : FirmwareAxis.values()) {
            if (closedRowOf(axis).isEmpty()) {
                return Optional.of(axis);
            }
        }
        return Optional.empty();
    }

    /**
     * 집행을 시작할 축. 아직 손대지 않은 첫 축이고, 없으면 재시도가 남겨 둔 커서의 축, 그것도 아니면 첫 축이다.
     * 착수의 신원 확인, 커서, 전원 차단 줄이 이 축의 자리에 놓인다. 앞 시도가 모두 구운 재시도가 첫 축(BIOS)에 적히지 않게 한다(HF66).
     */
    public FirmwareAxis startAxis() {
        return nextUntouchedAxis()
                .or(() -> Optional.ofNullable(FirmwareAxis.of(progress.getCurrentStep())))
                .orElse(FirmwareAxis.values()[0]);
    }

    /**
     * 다음에 실제로 구울 펌웨어. 손대지 않았고 굽기로 정해진 첫 펌웨어다. 굽기 행이 건너뛸 것은 지나친다.
     * 없으면 남은 것을 모두 건너뛰고 전원 투입으로 간다. 화면이 다음 할 일을 말할 때 쓴다.
     */
    public Optional<FirmwareAxis> nextAxisToFlash() {
        return java.util.Arrays.stream(FirmwareAxis.values())
                .filter(axis -> closedRowOf(axis).isEmpty())
                .filter(axis -> {
                    AxisResolution decided = resolutionOf(axis);
                    return decided != null && decided.isSelected();
                })
                .findFirst();
    }

    /** 그 펌웨어의 굽기 기록. 목표 버전이 적힌 마지막 기록이다. 반영 확인의 대조 기준과 화면의 이름이 여기서 나온다. */
    public Optional<ProvisioningHistory> flashRowOf(FirmwareAxis axis) {
        return history.stream()
                .filter(row -> row.getStepCode() == axis.getStep())
                .filter(row -> row.flashTargetVersion() != null)
                .reduce((earlier, later) -> later);
    }

    /**
     * 복귀 대기의 기점. 굽기 결과가 마지막으로 닫힌 시각과 마지막 전이 가운데 늦은 쪽(밑 시각) 뒤의 첫 전원 투입이다.
     * 전원 투입이 아직 없으면 밑 시각이다. 다시 켤 때마다 기점이 옮겨 가면 시한이 끝나지 않으므로 첫 투입에 둔다.
     * 재시도는 마지막 전이를 갱신하므로 복귀 대기가 재시도 시각부터 다시 열린다.
     */
    public LocalDateTime returnWaitSince() {
        LocalDateTime base = returnBase();
        return history.stream()
                .filter(row -> FlashLedger.isPowerOnEvent(row.flashFailureReason()))
                .map(ProvisioningHistory::getFinishedAt)
                .filter(java.util.Objects::nonNull)
                .filter(at -> base == null || !at.isBefore(base))
                .min(Comparator.naturalOrder())
                .orElse(base);
    }

    /** 복귀 대기의 밑 시각. 단계 사건 기록(전원, 대기 시한 만료, 운영자의 실패 전환)은 세지 않는다. */
    private LocalDateTime returnBase() {
        LocalDateTime transition = progress.getLastTransitionAt();
        return history.stream()
                .filter(row -> FirmwareAxis.of(row.getStepCode()) != null)
                .filter(row -> !FlashLedger.isPhaseLevel(row.flashFailureReason()))
                .map(ProvisioningHistory::getFinishedAt)
                .filter(java.util.Objects::nonNull)
                .max(Comparator.naturalOrder())
                .filter(closed -> transition == null || !transition.isAfter(closed))
                .orElse(transition);
    }

    /** 전원을 켠 뒤 게스트가 돌아왔는가 — 그 접촉이 곧 "POST 를 지났다" 는 신호다. */
    public boolean guestReturned() {
        LocalDateTime since = returnWaitSince();
        return server.getLastSeenAt() != null && since != null && server.getLastSeenAt().isAfter(since);
    }
}
