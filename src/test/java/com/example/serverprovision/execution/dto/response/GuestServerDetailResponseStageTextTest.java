package com.example.serverprovision.execution.dto.response;

import com.example.serverprovision.execution.engine.firmware.AxisFlashState;
import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link GuestServerDetailResponse#currentStageText()} · {@link GuestServerDetailResponse#failedStepNote()} — 스테퍼의
 * 국면 한 줄과 실패 사유는 화면이 조립하지 않고 응답이 만든다(S21-1). 개요와 단계 패널이 같은 말을 쓰게 하는 자리다.
 */
class GuestServerDetailResponseStageTextTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 9, 13, 10, 0, 0);

    private static GuestServerDetailResponse detail(GuestServerDetailResponse.FirmwareFlash flash,
                                                    GuestServerDetailResponse.FirmwareSetting setting,
                                                    GuestServerDetailResponse.OsInstall windows,
                                                    List<GuestServerDetailResponse.Step> steps) {
        return new GuestServerDetailResponse(
                UUID.randomUUID(), "web-01", null, null, UUID.randomUUID(), "aabbcc", null, null,
                GuestServerStatus.PROVISIONING, null, T0, T0,
                null, null, List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.FIRMWARE_UPDATING, T0, T0,
                        null, null, null, false, false, false, false, true),
                null, flash, setting, windows, null, List.of(), steps);
    }

    private static GuestServerDetailResponse.OsInstall windows(LocalDateTime servedAt, Long remaining, LocalDateTime completedAt) {
        return new GuestServerDetailResponse.OsInstall("Windows 계열", ReadinessGrade.READY, List.of(), servedAt, 2, 5, remaining, null, null, null, false, 0, completedAt, false, null,
                new GuestServerDetailResponse.WindowsInstall("WS2025", "Windows Server 2025", null, null, 0, 0, List.of(), null, null, null, null, List.of(), List.of(), List.of(), List.of()));   // R15-2 — driverSummary · driverEntries · driversSkipped · driverInstalls
    }

    @Test
    @DisplayName("굽는 중 — 도는 축 + 구간 문구 + 잔여 분을 한 줄로")
    void flashing_runningAxisWithStage() {
        var flash = new GuestServerDetailResponse.FirmwareFlash(true, List.of(
                new GuestServerDetailResponse.AxisFlash("BIOS", AxisFlashState.SUCCEEDED, "F29", null),
                new GuestServerDetailResponse.AxisFlash("BMC", AxisFlashState.RUNNING, "13.06.26", null)),
                "전원 투입: 게스트 복귀 대기",
                new GuestServerDetailResponse.FlashWait(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.FLASHING,
                        LocalDateTime.of(2026, 12, 13, 14, 7), "남은 시간 12분(14:07 까지)", false),
                null, false, null, true);

        assertThat(detail(flash, null, null, List.of()).currentStageText())
                .isEqualTo("BMC 굽는 중, 전원 투입: 게스트 복귀 대기, 남은 시간 12분(14:07 까지)");
        // 진행 경로는 구만 쓴다. 남은 시간은 같은 화면의 현재 상황 표에 있다.
        assertThat(detail(flash, null, null, List.of()).currentStagePhrase())
                .isEqualTo("BMC 굽는 중, 전원 투입: 게스트 복귀 대기");
    }

    @Test
    @DisplayName("굽기가 끝난 뒤(running=false)에는 굽기 문구를 내지 않는다 — 다음 단계의 것으로 넘어간다")
    void flashDone_fallsThroughToSetting() {
        var flash = new GuestServerDetailResponse.FirmwareFlash(false, List.of(
                new GuestServerDetailResponse.AxisFlash("BIOS", AxisFlashState.SUCCEEDED, "F29", null)), null, null, null, false, null, false);
        var setting = new GuestServerDetailResponse.FirmwareSetting(List.of(
                new GuestServerDetailResponse.AxisSetting("BIOS", AxisFlashState.SUCCEEDED, null, null, null, null),
                new GuestServerDetailResponse.AxisSetting("BMC", AxisFlashState.RUNNING, "재부팅: 게스트 복귀 대기", "남은 시간 3분(14:07 까지)", "2/4 적용", null)),
                null);

        assertThat(detail(flash, setting, null, List.of()).currentStageText())
                .isEqualTo("BMC 재부팅: 게스트 복귀 대기, 2/4 적용, 남은 시간 3분(14:07 까지)");
    }

    @Test
    @DisplayName("Windows 설치 중 — 서빙된 행만 '설치 중', 완료 뒤에는 null")
    void windows_servedOnly() {
        assertThat(detail(null, null, windows(T0, 58L, null), List.of()).currentStageText())
                .isEqualTo("설치 중, 재부팅 2/5, 남은 시간 58분");
        assertThat(detail(null, null, windows(T0, null, T0.plusHours(1)), List.of()).currentStageText()).isNull();
    }

    @Test
    @DisplayName("도는 것이 없으면 null — 화면은 열린 원장 행으로 폴백한다")
    void nothingRunning_null() {
        assertThat(detail(null, null, null, List.of()).currentStageText()).isNull();
    }

    @Test
    @DisplayName("failedStepNote — 실패한 세부 단계의 가장 최근 실패 행 사유, 다른 단계의 실패 행은 보지 않는다")
    void failedStepNote_matchesFailedStep() {
        List<GuestServerDetailResponse.Step> steps = List.of(
                new GuestServerDetailResponse.Step(ProvisioningPhase.RAID_CONFIGURATION, ProvisioningPhaseStep.RAID_APPLYING,
                        ProvisioningStatus.FAILED, T0, T0.plusMinutes(1), "지정 카드 불일치"),
                new GuestServerDetailResponse.Step(ProvisioningPhase.RAID_CONFIGURATION, ProvisioningPhaseStep.RAID_APPLYING,
                        ProvisioningStatus.FAILED, T0.plusMinutes(5), T0.plusMinutes(6), "재시도 뒤 다시 불일치"),
                new GuestServerDetailResponse.Step(ProvisioningPhase.DIAGNOSE_LINUX, ProvisioningPhaseStep.IPMI_SETTING,
                        ProvisioningStatus.FAILED, T0.plusMinutes(7), T0.plusMinutes(7), "BMC 계정 표준화 실패"));

        assertThat(failedAt(ProvisioningPhaseStep.RAID_APPLYING, steps).failedStepNote()).isEqualTo("재시도 뒤 다시 불일치");
        assertThat(failedAt(ProvisioningPhaseStep.RAID_APPLYING, List.of()).failedStepNote()).isNull();
        assertThat(failedAt(null, steps).failedStepNote()).isNull();   // 운영자 실패 처리 — 실패 세부 단계 없음
    }

    private static GuestServerDetailResponse failedAt(ProvisioningPhaseStep failedStep, List<GuestServerDetailResponse.Step> steps) {
        return new GuestServerDetailResponse(
                UUID.randomUUID(), "web-01", null, null, UUID.randomUUID(), "aabbcc", null, null,
                GuestServerStatus.FAILED, null, T0, T0,
                null, null, List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.RAID_CONFIGURATION, T0, T0,
                        T0.plusMinutes(8), failedStep, null, false, false, true, false, false),
                null, null, null, null, null, List.of(), steps);
    }


    @Test
    @DisplayName("HF48-3 세부 단계의 줄: 사건 줄은 첫 칸이 사건 이름이고 실패가 아니면 상태를 보이지 않는다. 작업의 줄은 종전대로다")
    void stepRow_displayNameAndShownStatus() {
        var flash = new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING, ProvisioningPhaseStep.BMC_UPDATING,
                ProvisioningStatus.SUCCEEDED, T0, T0.plusMinutes(5), "굽기 완료");
        var powerOn = new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING, ProvisioningPhaseStep.BMC_UPDATING,
                ProvisioningStatus.SUCCEEDED, T0, T0, "전원을 켰습니다.", "전원 투입");
        var returnFailed = new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING, ProvisioningPhaseStep.BMC_UPDATING,
                ProvisioningStatus.FAILED, T0, T0, "돌아오지 않았습니다.", "서버 복귀");

        assertThat(flash.displayName()).isEqualTo("BMC 굽기");
        assertThat(flash.shownStatus()).isEqualTo(ProvisioningStatus.SUCCEEDED);
        assertThat(powerOn.displayName()).isEqualTo("전원 투입");
        assertThat(powerOn.shownStatus()).isNull();
        assertThat(returnFailed.displayName()).isEqualTo("서버 복귀");
        assertThat(returnFailed.shownStatus()).isEqualTo(ProvisioningStatus.FAILED);
    }

    @Test
    @DisplayName("HF48-3 실패 지점의 이름은 그 실패 줄의 첫 칸과 같다. 줄이 없으면 세부 단계 이름, 운영자의 실패 전환이면 없다")
    void failurePointName_followsTheFailedRow() {
        List<GuestServerDetailResponse.Step> steps = List.of(
                new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING, ProvisioningPhaseStep.BMC_UPDATING,
                        ProvisioningStatus.SUCCEEDED, T0, T0, "전원을 켰습니다.", "전원 투입"),
                new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING, ProvisioningPhaseStep.BMC_UPDATING,
                        ProvisioningStatus.FAILED, T0.plusMinutes(20), T0.plusMinutes(20), "돌아오지 않았습니다.", "서버 복귀"));
        List<GuestServerDetailResponse.Step> flashFailed = List.of(
                new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING, ProvisioningPhaseStep.BMC_UPDATING,
                        ProvisioningStatus.FAILED, T0, T0.plusMinutes(30), "펌웨어 업데이트가 실패했습니다."));

        assertThat(failedAt(ProvisioningPhaseStep.BMC_UPDATING, steps).failurePointName()).isEqualTo("서버 복귀");
        assertThat(failedAt(ProvisioningPhaseStep.BMC_UPDATING, steps).failedStepNote()).isEqualTo("돌아오지 않았습니다.");
        assertThat(failedAt(ProvisioningPhaseStep.BMC_UPDATING, flashFailed).failurePointName()).isEqualTo("BMC 굽기");
        assertThat(failedAt(ProvisioningPhaseStep.RAID_APPLYING, List.of()).failurePointName())
                .isEqualTo(ProvisioningPhaseStep.RAID_APPLYING.getDescription());
        assertThat(failedAt(null, steps).failurePointName()).isNull();
    }
}
