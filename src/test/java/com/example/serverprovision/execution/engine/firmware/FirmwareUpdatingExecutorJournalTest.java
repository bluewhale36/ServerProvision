package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/** HF48-3 — 펌웨어 업데이트 단계가 자원 대기의 진입과 해제, 재시도를 세부 단계 내역에 남긴다. */
@ExtendWith(MockitoExtension.class)
class FirmwareUpdatingExecutorJournalTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 13, 17, 0);

    @Mock FirmwareResolutionProvider resolutionProvider;
    @Mock ProvisioningHistoryRecorder recorder;

    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    private ProvisioningProgress progress;
    private FirmwareUpdatingExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new FirmwareUpdatingExecutor(resolutionProvider, new FlashLedger(recorder));
        progress = ProvisioningProgress.builder().id(UUID.randomUUID())
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(T).build();
        progress.start(T);
    }

    @Test
    @DisplayName("대기 진입 줄은 막힌 펌웨어와 그 원인을 말한다. 건너뛰는 펌웨어는 대기의 까닭이 아니라 적지 않는다")
    void holdEnteredNamesTheBlockedFirmware() {
        given(resolutionProvider.resolveFor(server.getId())).willReturn(Optional.of(new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.DISABLED), AxisResolution.of(FirmwareAxisReason.MARKER_MISSING))));

        executor.onHoldEntered(server, progress, T);

        assertThat(writtenMeta()).contains("\"origin\":\"hold-enter\"")
                .contains("BMC: 펌웨어 파일의 무결성 표식이 없습니다.")
                .doesNotContain("BIOS:");
    }

    @Test
    @DisplayName("HF67 지정한 BIOS 펌웨어의 승인이 없어 든 대기: 대기 진입 줄이 그 원인을 말한다")
    void holdEnteredNamesTheUnapprovedFirmware() {
        given(resolutionProvider.resolveFor(server.getId())).willReturn(Optional.of(new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.NOT_APPROVED), AxisResolution.selected(2L, "13.06.27", "/fw/bmc"))));

        executor.onHoldEntered(server, progress, T);

        assertThat(writtenMeta()).contains("\"origin\":\"hold-enter\"")
                .contains("BIOS: 정의서가 지정한 펌웨어가 승인되지 않았습니다.")
                .doesNotContain("BMC:");
    }

    @Test
    @DisplayName("판정한 쪽이 지은 문장이 있으면 그것을 펌웨어 이름 없이 적는다. 그 문장이 스스로 펌웨어를 말한다. 두 펌웨어가 다 막혔으면 둘을 잇는다")
    void holdEnteredPrefersTheResolversSentence() {
        given(resolutionProvider.resolveFor(server.getId())).willReturn(Optional.of(new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED, "할당된 BIOS 세팅 템플릿이 삭제되어 호환을 확인할 수 없습니다."),
                AxisResolution.of(FirmwareAxisReason.SIGNATURE_INVALID))));

        executor.onHoldEntered(server, progress, T);

        assertThat(writtenMeta())
                .contains("\"detail\":\"할당된 BIOS 세팅 템플릿이 삭제되어 호환을 확인할 수 없습니다. BMC: 펌웨어 파일이 변조됐거나 손상됐습니다.\"");
    }

    @Test
    @DisplayName("줄을 쓰는 순간 막힌 펌웨어가 없으면(판정과 기록 사이에 자원이 돌아옴) 빈 문장 대신 정해 둔 문장을 적는다")
    void holdEnteredFallsBackWhenNothingIsBlocked() {
        given(resolutionProvider.resolveFor(server.getId())).willReturn(Optional.of(new FirmwareResolution(
                AxisResolution.selected(1L, "F29", "/fw/bios"), AxisResolution.selected(2L, "13.06.27", "/fw/bmc"))));

        executor.onHoldEntered(server, progress, T);

        assertThat(writtenMeta()).contains(FirmwareUpdatingExecutor.SHORTAGE_UNKNOWN);
    }

    @Test
    @DisplayName("대기 해제와 재시도도 한 줄씩 남는다")
    void releaseAndRetryAreJournaled() {
        executor.onHoldReleased(server, progress, T);
        assertThat(writtenMeta()).contains("\"origin\":\"hold-release\"").contains("자원이 갖춰져 다시 진행합니다.");

        org.mockito.Mockito.reset(recorder);
        executor.onRetried(server, progress, T);
        assertThat(writtenMeta()).contains("\"origin\":\"retry\"").contains("운영자가 재시도했습니다.");
    }

    @Test
    @DisplayName("단계에 들어오면 진입 줄을 그 시각으로 남긴다. 이 줄이 단계의 첫 줄이 되어 단계 머리의 시작 시각을 준다")
    void enteringIsJournaledAtTheEntryTime() {
        LocalDateTime enteredAt = T.minusMinutes(13);

        executor.onEntered(server, progress, enteredAt);

        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder).recordInstant(eq(server), eq(ProvisioningPhaseStep.BIOS_UPDATING),
                eq(ProvisioningStatus.SUCCEEDED), meta.capture(), eq(enteredAt));
        assertThat(meta.getValue()).contains("\"origin\":\"phase-enter\"")
                .contains("\"detail\":\"단계를 시작했습니다.\"");
    }

    private String writtenMeta() {
        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder).recordInstant(eq(server), eq(ProvisioningPhaseStep.BIOS_UPDATING),
                eq(ProvisioningStatus.SUCCEEDED), meta.capture(), any());
        return meta.getValue();
    }
}
