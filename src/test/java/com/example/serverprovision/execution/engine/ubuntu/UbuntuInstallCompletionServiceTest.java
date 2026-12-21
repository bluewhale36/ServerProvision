package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.osinstall.LinuxInstallLedger;
import com.example.serverprovision.execution.dto.request.LinuxInstallCompletionRequest;
import com.example.serverprovision.execution.dto.response.OsInstallCompletionResponse;
import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.osinstall.InstallConfirmation;
import com.example.serverprovision.execution.engine.phase.PhaseCursorAdvancer;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.exception.AgentReportRejectedException;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.GuestPrincipalLoader;
import com.example.serverprovision.global.security.springsecurity.guest.GuestPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import com.example.serverprovision.execution.dto.request.OsInstallErrorReportRequest;
import com.example.serverprovision.execution.engine.osinstall.OsInstallFailure;

/**
 * E4-1-c-5 — Ubuntu 첫 부팅 완료 보고는 RHEL 과 같은 규칙으로 행을 닫고, 설치 프로그램 오류 보고는 열린 행을 INSTALLER_ERROR 로 닫아
 * 진행을 실패로 바꾸고 같은 뒷정리를 한다. 같은 오류 보고가 다시 오면 no-op, 열린 행이 없는데 다른 사유면 409.
 */
@ExtendWith(MockitoExtension.class)
class UbuntuInstallCompletionServiceTest {

    private static final GuestPrincipal GUEST = new GuestPrincipal(UUID.randomUUID(), UUID.randomUUID());
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 16, 0);
    private static final UUID SYSTEM_UUID = UUID.fromString("4c4c4544-0042-3510-8051-b4c04f4e3332");
    private static final String TARGET_DISK = "wwn-0x600508e000000000";

    @Mock GuestPrincipalLoader guestPrincipalLoader;
    @Mock ProvisioningProgressRepository progressRepository;
    @Mock ProvisioningHistoryRepository historyRepository;
    @Mock ProvisioningHistoryRecorder recorder;
    @Mock PhaseCursorAdvancer cursorAdvancer;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock UbuntuInstaller installer;
    @Mock com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingCloser osSettingCloser;
    @Mock UbuntuInstallationResolutionProvider provider;

    private final GuestServer guest = GuestServer.builder().id(UUID.randomUUID()).systemUUID(SYSTEM_UUID).build();
    private UbuntuInstallLedger ledger;
    private UbuntuInstallCompletionService service;

    @BeforeEach
    void setUp() {
        ledger = new UbuntuInstallLedger(recorder, historyRepository, new ObjectMapper());
        service = new UbuntuInstallCompletionService(guestPrincipalLoader, progressRepository, cursorAdvancer, eventPublisher,
                ledger, installer, osSettingCloser, provider);
        lenient().when(guestPrincipalLoader.require(GUEST)).thenReturn(guest);
    }

    private ProvisioningProgress installing() {
        ProvisioningProgress p = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(guest)
                .currentStep(ProvisioningPhaseStep.OS_INSTALLING).lastTransitionAt(NOW).build();
        p.start(NOW);
        p.positionAt(ProvisioningPhaseStep.OS_INSTALLING, NOW);
        given(progressRepository.findByGuestServer_Id(guest.getId())).willReturn(Optional.of(p));
        return p;
    }

    private ProvisioningHistory openRow() {
        String meta = "{\"origin\":\"ubuntu-install\",\"iso\":31,\"release\":\"Ubuntu 24.04.1\",\"tree\":\"Ubuntu 24.04.5\","
                + "\"served\":\"" + NOW.minusMinutes(25) + "\",\"reentries\":0,\"targetDisk\":\"" + TARGET_DISK + "\"}";
        ProvisioningHistory row = ProvisioningHistory.openRunning(guest, ProvisioningPhaseStep.OS_INSTALLING, NOW.minusMinutes(25), meta);
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeAndStatusOrderByCreatedAtDesc(
                guest.getId(), ProvisioningPhaseStep.OS_INSTALLING, ProvisioningStatus.RUNNING)).willReturn(Optional.of(row));
        return row;
    }

    @Test
    @DisplayName("완료 보고: 열린 행을 SUCCEEDED 로 닫고 디스크 · 대상 서버를 대조하며 서빙 뒷정리를 한다")
    void complete_closesLikeRhel() {
        ProvisioningProgress p = installing();
        ProvisioningHistory row = openRow();
        willAnswer(inv -> { p.markCompleted(inv.getArgument(2)); return null; })
                .given(cursorAdvancer).advanceOrComplete(eq(p), eq(guest.getId()), any());

        guest.issueTokenIfAbsent();
        OsInstallCompletionResponse res = service.complete(GUEST, new LinuxInstallCompletionRequest("ubuntu", "24.04",
                "Ubuntu 24.04.1 LTS", "6.8.0-41-generic", "ubuntu-node-01", TARGET_DISK, SYSTEM_UUID.toString(), null));

        assertThat(res.closed()).isTrue();
        assertThat(guest.getGuestToken()).isNull();   // HF57 — 완료 보고를 받아들이면 게스트 토큰을 없앤다
        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.SUCCEEDED);
        LinuxInstallLedger.LinuxCompletion c = ledger.completionOf(row).orElseThrow();
        assertThat(c.osPrettyName()).isEqualTo("Ubuntu 24.04.1 LTS");
        assertThat(c.diskConfirmation()).isEqualTo(InstallConfirmation.CONFIRMED);
        assertThat(c.identityConfirmation()).isEqualTo(InstallConfirmation.CONFIRMED);
        verify(installer).releaseAfterCompletion(guest);
    }

    @Test
    @DisplayName("오류 보고: 열린 행을 INSTALLER_ERROR 로 닫고(detail 은 화면 문장, 단계 · 로그 끝은 meta installerLog, CP5 O-1) 진행 실패 · 뒷정리 · 이벤트")
    void installerError_failsStep() {
        ProvisioningProgress p = installing();
        ProvisioningHistory row = openRow();

        OsInstallCompletionResponse res = service.reportInstallerError(GUEST, new OsInstallErrorReportRequest("autoinstall", "curtin: disk not found"));

        assertThat(res.closed()).isTrue();
        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(ledger.reasonOf(row)).isEqualTo(OsInstallFailure.INSTALLER_ERROR.code());
        Map<?, ?> meta = new tools.jackson.databind.ObjectMapper().readValue(row.getStatusMeta(), Map.class);
        assertThat(meta.get("installerLog")).isEqualTo("stage=autoinstall\ncurtin: disk not found");
        assertThat(meta.get("detail")).isEqualTo("설치 프로그램이 오류로 멈췄습니다. 서버의 설치 로그를 확인해야 합니다.");
        assertThat(ledger.failureMessageOf(row)).contains("설치 프로그램이 오류로 멈췄습니다. 서버의 설치 로그를 확인해야 합니다.");
        assertThat(p.isFailed()).isTrue();
        verify(installer).releaseAfterCompletion(guest);
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(guest.getId()));
    }

    @Test
    @DisplayName("HF56 오류 보고: 로그 끝의 install_package 프레임과 정의서 추가 패키지 이름으로 원인을 가려 detail · 카드 문구에는 원인만, 할 일은 meta guidance 에 따로 적는다(막지 않는 원인, 디자인 판정)")
    void installerError_diagnosedMissingPackage() {
        installing();
        ProvisioningHistory row = openRow();
        given(provider.osSettingFor(guest.getId())).willReturn(java.util.Optional.of(
                new com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan(java.util.Optional.empty(),
                        java.util.List.of(), java.util.List.of("vim", "no-such-pkg-test"), java.util.List.of())));

        service.reportInstallerError(GUEST, new OsInstallErrorReportRequest("autoinstall",
                "in postinstall  await self.install_package(context=context, package=no-such-pkg-test)"));

        Map<?, ?> meta = new tools.jackson.databind.ObjectMapper().readValue(row.getStatusMeta(), Map.class);
        assertThat(ledger.reasonOf(row)).isEqualTo(OsInstallFailure.INSTALLER_ERROR.code());
        String message = "추가 패키지(no-such-pkg-test) 설치에 실패해 OS 설치가 멈췄습니다.";
        assertThat(meta.get("detail")).isEqualTo(message);
        assertThat(ledger.failureMessageOf(row)).contains(message);
        assertThat(ledger.failureGuidanceOf(row))
                .contains("정의서의 패키지 이름이 맞으면 다시 시도하고, 틀리면 정의서를 고친 뒤 서버를 회수하고 다시 투입해야 합니다.");
        assertThat(meta.get("installerCause")).isEqualTo("PACKAGE_INSTALL_FAILED");
        assertThat(row.installerCause()).isEqualTo("PACKAGE_INSTALL_FAILED");
    }

    @Test
    @DisplayName("같은 오류 보고가 다시 오면(이미 INSTALLER_ERROR 로 닫힘) no-op, 열린 행이 없고 다른 사유면 409")
    void installerError_duplicateOrNoOpenRow() {
        installing();
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeAndStatusOrderByCreatedAtDesc(any(), any(), any()))
                .willReturn(Optional.empty());
        ProvisioningHistory closed = ProvisioningHistory.openRunning(guest, ProvisioningPhaseStep.OS_INSTALLING, NOW, "{\"origin\":\"ubuntu-install\"}");
        ledger.abortRunning(closed, OsInstallFailure.INSTALLER_ERROR, "x", NOW);
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(any(), any())).willReturn(Optional.of(closed));

        assertThat(service.reportInstallerError(GUEST, new OsInstallErrorReportRequest("autoinstall", "again")).closed()).isFalse();

        ProvisioningHistory timedOut = ProvisioningHistory.openRunning(guest, ProvisioningPhaseStep.OS_INSTALLING, NOW, "{\"origin\":\"ubuntu-install\"}");
        ledger.abortRunning(timedOut, OsInstallFailure.INSTALL_TIMEOUT, "x", NOW);
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(any(), any())).willReturn(Optional.of(timedOut));
        assertThatThrownBy(() -> service.reportInstallerError(GUEST, new OsInstallErrorReportRequest("autoinstall", "late")))
                .isInstanceOf(AgentReportRejectedException.class);
        verify(installer, never()).releaseAfterCompletion(any());
    }
}
