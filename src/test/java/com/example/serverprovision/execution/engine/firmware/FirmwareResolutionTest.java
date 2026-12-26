package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 앞 시도에서 처리된 펌웨어를 착수 전 등급에서 빼는 것을 고정한다(HF70). 재시도한 서버가 다 구운 BIOS 의 승인을 기다리지 않는다. */
class FirmwareResolutionTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 26, 11, 0);
    private static final AxisResolution BMC_SELECTED = AxisResolution.selected(2L, "13.06.27", "/fw/bmc.ima_enc");
    private static final AxisResolution BIOS_NOT_APPROVED = AxisResolution.of(FirmwareAxisReason.NOT_APPROVED);

    @Test
    @DisplayName("아직 굽지 않은 BIOS 의 미승인은 종전대로 차단이고 까닭을 말한다")
    void untouchedBlockedAxis_blocks() {
        FirmwareResolution resolution = new FirmwareResolution(BIOS_NOT_APPROVED, BMC_SELECTED);

        assertThat(resolution.grade()).isEqualTo(ReadinessGrade.BLOCKED);
        assertThat(resolution.blockedCauses()).isEqualTo("BIOS: 정의서가 지정한 펌웨어가 승인되지 않았습니다.");
        assertThat(resolution.wireSummary()).isEqualTo("BIOS=NOT_APPROVED BMC=13.06.27");
    }

    @Test
    @DisplayName("이미 구운 BIOS 는 미승인이어도 등급, 근거, 대기 사유에 들지 않는다")
    void settledBlockedAxis_isIgnored() {
        FirmwareResolution resolution = new FirmwareResolution(BIOS_NOT_APPROVED, BMC_SELECTED)
                .withSettled(Set.of(FirmwareAxis.BIOS));

        assertThat(resolution.grade()).isEqualTo(ReadinessGrade.READY);
        assertThat(resolution.notes()).isEmpty();
        assertThat(resolution.blockedCauses()).isEmpty();
        assertThat(resolution.wireSummary()).isEqualTo("BIOS=DONE BMC=13.06.27");
    }

    @Test
    @DisplayName("BIOS 를 구웠어도 남은 BMC 가 차단이면 기다리고, 까닭은 BMC 만 말한다")
    void remainingBlockedAxis_stillBlocks() {
        FirmwareResolution resolution = new FirmwareResolution(BIOS_NOT_APPROVED,
                AxisResolution.of(FirmwareAxisReason.SIGNATURE_INVALID)).withSettled(Set.of(FirmwareAxis.BIOS));

        assertThat(resolution.grade()).isEqualTo(ReadinessGrade.BLOCKED);
        assertThat(resolution.blockedCauses()).isEqualTo("BMC: 펌웨어 파일이 변조됐거나 손상됐습니다.");
        assertThat(resolution.notes()).hasSize(1);
    }

    @Test
    @DisplayName("둘 다 처리됐으면 자원이 어떤 상태든 준비됨이다. 남은 일은 전원 투입과 반영 확인뿐이다")
    void allSettled_isReady() {
        FirmwareResolution resolution = new FirmwareResolution(BIOS_NOT_APPROVED,
                AxisResolution.of(FirmwareAxisReason.NO_CANDIDATE)).withSettled(Set.of(FirmwareAxis.BIOS, FirmwareAxis.BMC));

        assertThat(resolution.grade()).isEqualTo(ReadinessGrade.READY);
    }

    @Test
    @DisplayName("처리된 펌웨어는 종결 행으로 읽는다. 전원 사건과 열린 굽기 기록은 세지 않는다")
    void settledAxes_areReadFromClosedAxisRows() {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        ProvisioningHistory biosFlashed = ProvisioningHistory.instant(server, FirmwareAxis.BIOS.getStep(),
                ProvisioningStatus.SUCCEEDED, ProvisioningHistory.flashOutcomeMeta(FlashLedger.FLASH_COMPLETED, "전송 완료"), T);
        ProvisioningHistory bmcPowerOff = ProvisioningHistory.instant(server, FirmwareAxis.BMC.getStep(),
                ProvisioningStatus.SUCCEEDED, ProvisioningHistory.flashOutcomeMeta(FlashLedger.POWER_OFF, "전원 차단"), T);
        ProvisioningHistory bmcUnreachable = ProvisioningHistory.instant(server, FirmwareAxis.BMC.getStep(),
                ProvisioningStatus.FAILED, ProvisioningHistory.flashOutcomeMeta(FlashLedger.BMC_UNREACHABLE, "연결 불가"), T);
        ProvisioningHistory bmcOpen = ProvisioningHistory.openRunning(server, FirmwareAxis.BMC.getStep(), T,
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/task/1"));

        assertThat(FlashLedger.settledAxesOf(List.of(biosFlashed, bmcPowerOff, bmcUnreachable, bmcOpen)))
                .containsExactly(FirmwareAxis.BIOS);
        assertThat(FlashLedger.settledAxesOf(List.of())).isEmpty();
    }
}
