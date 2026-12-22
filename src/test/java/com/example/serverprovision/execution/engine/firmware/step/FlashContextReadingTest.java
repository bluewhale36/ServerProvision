package com.example.serverprovision.execution.engine.firmware.step;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 굽기 문맥이 원장과 진행에서 읽어 내는 판정 가운데 워커와 화면이 함께 쓰는 것을 본다. */
class FlashContextReadingTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 13, 14, 0);
    private static final Duration GRACE = Duration.ofMinutes(5);

    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    private final FirmwareUpdateProvider provider = Mockito.mock(FirmwareUpdateProvider.class);

    private ProvisioningProgress beforeStart() {
        ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID())
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(T).build();
        progress.start(T);
        return progress;
    }

    private static FirmwareResolution ready() {
        return new FirmwareResolution(AxisResolution.selected(1L, "F29", "/opt/fw/bios/image.RBU"),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc/image.ima_enc"));
    }

    private FlashContext context(ProvisioningProgress progress, List<ProvisioningHistory> history,
                                 FirmwareResolution resolution, FirmwareUpdateProvider chosen, LocalDateTime now) {
        return new FlashContext(server, progress, null, history, resolution, chosen, now);
    }

    @Test
    @DisplayName("착수 전인데 굽기 계획이 막혔거나 굽기 수단이 없으면 워커가 지나치는 상태다. 건너뜀 행과 화면이 이 판정을 함께 읽는다")
    void blockedBeforeStart() {
        FirmwareResolution blocked = new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED, "구울 수 없습니다."),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc/image.ima_enc"));

        assertThat(context(beforeStart(), List.of(), ready(), provider, T).blockedBeforeStart()).isFalse();
        assertThat(context(beforeStart(), List.of(), blocked, provider, T).blockedBeforeStart()).isTrue();
        assertThat(context(beforeStart(), List.of(), null, provider, T).blockedBeforeStart()).isTrue();
        assertThat(context(beforeStart(), List.of(), ready(), null, T).blockedBeforeStart()).isTrue();

        FlashContext unready = context(beforeStart(), List.of(), blocked, provider, T);
        assertThat(new SkipUnreadyStep(null).matches(unready)).isEqualTo(unready.blockedBeforeStart());

        ProvisioningProgress running = beforeStart();
        running.positionAt(ProvisioningPhaseStep.BIOS_UPDATING, T);
        assertThat(context(running, List.of(), blocked, provider, T).blockedBeforeStart()).isFalse();
    }

    @Test
    @DisplayName("운영자의 수동 실패 전환 행은 그 펌웨어의 굽기 결과가 아니다. 재시도한 뒤 그 펌웨어를 처리된 것으로 읽지 않는다")
    void operatorStopRowDoesNotCloseTheAxis() {
        ProvisioningHistory operatorStop = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED, ProvisioningHistory.OPERATOR_ORIGIN_META, T.plusMinutes(1));
        FlashContext context = context(beforeStart(), List.of(operatorStop), ready(), provider, T.plusMinutes(2));

        assertThat(context.closedRowOf(FirmwareAxis.BIOS)).isEmpty();
        assertThat(context.nextUntouchedAxis()).contains(FirmwareAxis.BIOS);
    }

    @Test
    @DisplayName("BMC 굽기 기록이 열려 있거나 닫힌 지 여유 시간 안이면 BMC 재기동을 기다리는 중이다")
    void bmcRebootExpectedWhileOrJustAfterBmcFlash() {
        ProvisioningHistory open = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/redfish/v1/TaskService/Tasks/3"));
        assertThat(context(beforeStart(), List.of(open), ready(), provider, T.plusMinutes(20)).bmcRebootExpected(GRACE)).isTrue();

        ProvisioningHistory closed = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/redfish/v1/TaskService/Tasks/3"));
        closed.closeFlash(ProvisioningStatus.SUCCEEDED, FlashLedger.FLASH_COMPLETED, "굽기 완료", T.plusMinutes(8));
        assertThat(context(beforeStart(), List.of(closed), ready(), provider, T.plusMinutes(12)).bmcRebootExpected(GRACE)).isTrue();
        assertThat(context(beforeStart(), List.of(closed), ready(), provider, T.plusMinutes(14)).bmcRebootExpected(GRACE)).isFalse();
    }

    @Test
    @DisplayName("재기동이라고 말하는 것은 BMC 굽기가 끝났다고 판정한 뒤의 여유 시간 안뿐이다. 굽는 중이거나 작업 경로가 없으면 아니다")
    void bmcRebootingAfterFlashOnlyOnceTheFlashIsClosed() {
        ProvisioningHistory open = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/redfish/v1/TaskService/Tasks/3"));
        assertThat(context(beforeStart(), List.of(open), ready(), provider, T.plusMinutes(2)).bmcRebootingAfterFlash(GRACE)).isFalse();
        // 굽는 중에도 경고 띠는 여유 시간으로 미룬다. 말만 달라진다.
        assertThat(context(beforeStart(), List.of(open), ready(), provider, T.plusMinutes(2)).bmcRebootExpected(GRACE)).isTrue();

        ProvisioningHistory closed = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/redfish/v1/TaskService/Tasks/3"));
        closed.closeFlash(ProvisioningStatus.SUCCEEDED, FlashLedger.FLASH_COMPLETED, "굽기 완료", T.plusMinutes(8));
        assertThat(context(beforeStart(), List.of(closed), ready(), provider, T.plusMinutes(12)).bmcRebootingAfterFlash(GRACE)).isTrue();
        assertThat(context(beforeStart(), List.of(closed), ready(), provider, T.plusMinutes(14)).bmcRebootingAfterFlash(GRACE)).isFalse();

        ProvisioningHistory noTask = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, null));
        noTask.closeFlash(ProvisioningStatus.SUCCEEDED, FlashLedger.FLASH_COMPLETED, "굽기 완료", T.plusMinutes(8));
        assertThat(context(beforeStart(), List.of(noTask), ready(), provider, T.plusMinutes(9)).bmcRebootingAfterFlash(GRACE)).isFalse();
    }

    @Test
    @DisplayName("BMC 를 굽지 않고 건너뛴 기록과 BIOS 굽기 기록은 BMC 재기동으로 읽지 않는다")
    void skippedBmcOrBiosFlashIsNotABmcReboot() {
        ProvisioningHistory skipped = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BMC_UPDATING,
                ProvisioningStatus.SKIPPED, ProvisioningHistory.flashOutcomeMeta(FlashLedger.RESOLVE_SKIPPED, "대상 없음"), T);
        ProvisioningHistory bios = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("F29", 1L, "/redfish/v1/TaskService/Tasks/2"));

        assertThat(context(beforeStart(), List.of(skipped, bios), ready(), provider, T.plusMinutes(1)).bmcRebootExpected(GRACE))
                .isFalse();
    }
}
