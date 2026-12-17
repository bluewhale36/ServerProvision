package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.WorkerObservations;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolutionProvider;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import com.example.serverprovision.execution.engine.phase.HoldTtlPolicy;
import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import com.example.serverprovision.execution.engine.raid.RaidConfigurationResolutionProvider;
import com.example.serverprovision.execution.engine.setting.SettingLedger;
import com.example.serverprovision.execution.engine.windows.WindowsInstallLedger;
import com.example.serverprovision.execution.engine.windows.WindowsInstallReadinessResolver;
import com.example.serverprovision.execution.engine.windows.WindowsInstallTarget;
import com.example.serverprovision.execution.engine.windows.WindowsInstallTimeoutPolicy;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.execution.repository.HostNicBindingRepository;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.repository.RaidVolumeRepository;
import com.example.serverprovision.execution.wininstall.catalog.InstallSourceSnapshot;
import com.example.serverprovision.execution.wininstall.catalog.WindowsImage;
import com.example.serverprovision.execution.wininstall.vo.WindowsImageName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * E4-1-a-3 CP4 — 상세 응답의 Windows 설치 카드 조립. 준비도는 실행기와 같은 조립기(mock)에서, 진행은 실 원장(meta 왕복)에서,
 * 잔여 분은 실 시한 정책에서 온다 — 화면과 실행기가 같은 값을 보는지가 요점이다.
 */
@ExtendWith(MockitoExtension.class)
class GuestServerQueryServiceWindowsInstallTest {

    private static final WindowsImageName STANDARD = new WindowsImageName("Windows Server 2025 SERVERSTANDARD");

    @Mock GuestServerRepository guestServerRepository;
    @Mock GuestServerDetailRepository detailRepository;
    @Mock HostNicBindingRepository nicRepository;
    @Mock ProvisioningProgressRepository progressRepository;
    @Mock ProvisioningHistoryRepository historyRepository;
    @Mock FirmwareResolutionProvider firmwareResolutionProvider;
    @Mock RaidConfigurationResolutionProvider raidConfigurationResolutionProvider;
    @Mock RaidVolumeRepository raidVolumeRepository;
    @Mock HoldTtlPolicy holdTtlPolicy;
    @Mock RetryPolicy retryPolicy;
    @Mock ProvisioningHistoryRecorder recorder;
    @Mock WindowsInstallReadinessResolver resolver;
    @Mock com.example.serverprovision.execution.engine.osinstall.OsInstallingExecutor executor;
    @Mock com.example.serverprovision.execution.engine.osinstall.OsFamilyInstaller windowsInstaller;
    @Mock com.example.serverprovision.execution.engine.osinstall.OsFamilyNameProvider familyNames;
    @Mock com.example.serverprovision.execution.engine.rhel.RhelInstallReadinessResolver rhelResolver;

    private final LocalDateTime now = LocalDateTime.now();
    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    private WindowsInstallLedger ledger;
    private GuestServerQueryService service;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(recorder.openRunning(any(), any(), any(), any())).thenAnswer(inv -> ProvisioningHistory.openRunning(
                inv.getArgument(0), inv.getArgument(1), inv.getArgument(2), inv.getArgument(3)));
        ledger = new WindowsInstallLedger(recorder, historyRepository, new ObjectMapper());
        stubWindowsFamily();
        service = new GuestServerQueryService(guestServerRepository, raidConfigurationResolutionProvider,
                raidVolumeRepository, detailRepository, nicRepository, progressRepository, historyRepository,
                firmwareResolutionProvider, holdTtlPolicy, retryPolicy, new FlashTimeoutPolicy(new MockEnvironment()),
                new SettingLedger(recorder, new ObjectMapper()), new WorkerObservations(), new ObjectMapper(),
                executor, familyNames,
                new OsInstallCardAssemblers(List.of(new WindowsInstallCardAssembler(resolver, ledger))),
                org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingLedger.class),
                java.time.Clock.systemDefaultZone(),
                new com.example.serverprovision.execution.engine.firmware.FlashProgressBoard(),
                new com.example.serverprovision.execution.engine.WorkerStallBoard(event -> { }),
                new com.example.serverprovision.execution.engine.firmware.BmcContactBoard(new MockEnvironment()),
                new com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProviders(List.of()),
                org.mockito.Mockito.mock(com.example.serverprovision.execution.collection.service.BiosCollectionGuard.class));
        given(guestServerRepository.findById(server.getId())).willReturn(Optional.of(server));
        given(detailRepository.findByServerIdWithBoardModel(server.getId())).willReturn(Optional.empty());
        given(nicRepository.findAllByServerIdOrderByPrimary(server.getId())).willReturn(List.of());
        given(firmwareResolutionProvider.resolveFor(any())).willReturn(Optional.empty());
    }

    /**
     * 실행기를 Windows 계열 하나만 아는 모습으로 세운다 — 행의 주인은 Windows 원장이 판정하고, 정의서를 맡는지 · 준비도는
     * Windows 조립기(mock)가 정한다. 카드가 실행기와 같은 값을 보는지가 요점이라 판정은 실제 원장 · 시한을 쓴다.
     */
    private void stubWindowsFamily() {
        org.mockito.Mockito.lenient().when(windowsInstaller.ledger()).thenReturn(ledger);
        org.mockito.Mockito.lenient().when(windowsInstaller.timeoutPolicy())
                .thenReturn(new WindowsInstallTimeoutPolicy(Duration.ofMinutes(60), 5, Duration.ofMinutes(30)));
        org.mockito.Mockito.lenient().when(executor.ownerOf(any())).thenAnswer(inv ->
                ledger.owns(inv.getArgument(0)) ? Optional.of(windowsInstaller) : Optional.empty());
        org.mockito.Mockito.lenient().when(executor.installerOf(any(), any())).thenAnswer(inv -> {
            Optional<ProvisioningHistory> latest = inv.getArgument(1);
            return latest.isPresent() || resolver.resolve(server.getId()).isPresent()
                    ? Optional.of(windowsInstaller) : Optional.empty();
        });
        org.mockito.Mockito.lenient().when(executor.readiness(any(), any())).thenAnswer(inv ->
                resolver.resolve(server.getId()).map(WindowsInstallReadinessResolver.Resolved::readiness).orElseGet(PhaseReadiness::ready));
        org.mockito.Mockito.lenient().when(familyNames.familyLabelOf(any())).thenAnswer(inv ->
                resolver.resolve(server.getId()).map(r -> "Windows 계열"));
    }

    private static WindowsImage image() {
        return new WindowsImage(2, STANDARD, "Windows Server 2025 Standard (데스크톱 환경)", "ServerStandard", "Server", "ko-KR", "10.0.26100.1742");
    }

    private static WindowsInstallReadinessResolver.Resolved resolved(PhaseReadiness readiness) {
        return new WindowsInstallReadinessResolver.Resolved(WindowsInstallTarget.windows(STANDARD, "P@ss"),
                InstallSourceSnapshot.present(List.of(image()), 1L, Instant.now()), Optional.of(image()), readiness, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), com.example.serverprovision.execution.engine.windows.WindowsDriverSelection.Selection.EMPTY);
    }

    private ProvisioningProgress progressAt(ProvisioningPhaseStep step) {
        ProvisioningProgress p = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(step).lastTransitionAt(now).build();
        p.start(now);
        return p;
    }

    private GuestServerDetailResponse.OsInstall cardWith(ProvisioningProgress progress, List<ProvisioningHistory> rows) {
        given(progressRepository.findByGuestServer_Id(server.getId())).willReturn(Optional.of(progress));
        given(historyRepository.findAllByServerIdOrderByStartedAt(server.getId())).willReturn(rows);
        return service.findDetail(server.getId()).osInstall();
    }

    @Test
    @DisplayName("창 밖 + 원장 행 없음 → 카드 null(화면은 그리지 않는다)")
    void outsideWindow_noCard() {
        given(resolver.resolve(server.getId())).willReturn(Optional.empty());
        assertThat(cardWith(progressAt(ProvisioningPhaseStep.DIAGNOSTIC_BOOTING), List.of())).isNull();
    }

    @Test
    @DisplayName("서빙 전 · READY — 이미지 · 표시명 · 등급 READY · served false · 잔여 null · 상한 5")
    void beforeServing_ready() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));

        var card = cardWith(progressAt(ProvisioningPhaseStep.OS_INSTALLING), List.of());

        assertThat(((GuestServerDetailResponse.WindowsInstall) card.detail()).imageName()).isEqualTo(STANDARD.value());
        assertThat(((GuestServerDetailResponse.WindowsInstall) card.detail()).imageDisplayName()).isEqualTo("Windows Server 2025 Standard (데스크톱 환경)");
        assertThat(card.readinessGrade()).isEqualTo(ReadinessGrade.READY);
        assertThat(card.served()).isFalse();
        assertThat(card.remainingMinutes()).isNull();
        assertThat(card.maxReentries()).isEqualTo(5);
        assertThat(card.failedReason()).isNull();
        assertThat(card.holding()).isFalse();
    }

    @Test
    @DisplayName("설치 중 — RUNNING 행의 served · reentries 와 시한 정책의 잔여 분(60 - 경과)이 카드에 실린다")
    void running_projectsLedgerRow() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));
        LocalDateTime served = now.minusMinutes(18).minusSeconds(10);
        ProvisioningHistory row = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), served);
        ledger.bumpReentry(row, now.minusMinutes(9));
        ledger.bumpReentry(row, now.minusMinutes(2));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, served);

        var card = cardWith(progress, List.of(row));

        assertThat(card.served()).isTrue();
        assertThat(card.servedAt()).isEqualTo(served);
        assertThat(card.reentries()).isEqualTo(2);
        assertThat(card.remainingMinutes()).isEqualTo(42L);
        assertThat(card.failedReason()).isNull();
    }

    @Test
    @DisplayName("실패 — 원장이 닫은 FAILED 행의 사유(REPXE_LOOP)가 실리고 served 는 false(열린 행 없음)")
    void failed_showsReason() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));
        ProvisioningHistory row = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), now.minusMinutes(30));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now.minusMinutes(30));
        ledger.failRunning(server, progress, row, com.example.serverprovision.execution.engine.osinstall.OsInstallFailure.REPXE_LOOP, "재진입 6회", now);

        var card = cardWith(progress, List.of(row));

        assertThat(card.failedReason()).isEqualTo("REPXE_LOOP");
        assertThat(card.served()).isFalse();
        assertThat(card.reentries()).isZero();
    }

    @Test
    @DisplayName("결손 대기 — BLOCKED 사유 목록 + holding + 대기 잔여 분(HoldTtlPolicy)")
    void holding_showsNotesAndTtl() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(
                PhaseReadiness.of(ReadinessGrade.BLOCKED, List.of("install.wim 없음 — 대시보드 Windows 설치 소스 영역"), "install.wim missing"))));
        given(holdTtlPolicy.remainingMinutes(any(), any())).willReturn(100L);
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        progress.holdForShortage(now);

        var card = cardWith(progress, List.of());

        assertThat(card.readinessGrade()).isEqualTo(ReadinessGrade.BLOCKED);
        assertThat(card.readinessNotes()).containsExactly("install.wim 없음 — 대시보드 Windows 설치 소스 영역");
        assertThat(card.holding()).isTrue();
        assertThat(card.holdRemainingMinutes()).isEqualTo(100L);
    }

    @Test
    @DisplayName("할당이 사라졌어도 원장 행이 있으면 카드는 남는다 — 이미지는 행에서, 준비도는 없음")
    void ledgerOnly_keepsCard() {
        given(resolver.resolve(server.getId())).willReturn(Optional.empty());
        ProvisioningHistory row = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), now.minusMinutes(3));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now.minusMinutes(3));

        var card = cardWith(progress, List.of(row));

        assertThat(card).isNotNull();
        assertThat(((GuestServerDetailResponse.WindowsInstall) card.detail()).imageName()).isEqualTo(STANDARD.value());
        assertThat(card.readinessGrade()).isNull();
        assertThat(card.served()).isTrue();
    }

    @Test
    @DisplayName("CP5 F-1 — 운영자 수동 실패로 닫힌 행은 OPERATOR 사유 · 실패 뒤 남은 열린 행(구 데이터)은 진행으로 보지 않는다")
    void operatorFailed_showsReason_andIgnoresStaleRunningRow() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));
        ProvisioningHistory row = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), now.minusMinutes(10));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now.minusMinutes(10));
        progress.markFailedManually(now);
        ledger.abortRunning(row, com.example.serverprovision.execution.engine.osinstall.OsInstallFailure.OPERATOR, "운영자 수동 실패 전환", now);

        var card = cardWith(progress, List.of(row));
        assertThat(card.failedReason()).isEqualTo("OPERATOR");
        assertThat(card.served()).isFalse();

        ProvisioningHistory stale = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), now.minusMinutes(5));   // 훅 이전에 남은 열린 행
        ProvisioningProgress failedProgress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        failedProgress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now.minusMinutes(5));
        failedProgress.markFailedManually(now);
        var staleCard = cardWith(failedProgress, List.of(stale));
        assertThat(staleCard.served()).isFalse();
        assertThat(staleCard.failedReason()).isNull();
    }

    @Test
    @DisplayName("CV-11 — 회수가 닫은 행은 진행 신호가 그대로여도 DECOMMISSIONED 사유로 보이고, 설치 중 · 준비도로 보이지 않는다")
    void decommissioned_showsReason_notRunningNorReadiness() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));
        ProvisioningHistory row = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), now.minusMinutes(10));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now.minusMinutes(10));
        server.decommission(now);
        ledger.abortRunning(row, com.example.serverprovision.execution.engine.osinstall.OsInstallFailure.DECOMMISSIONED, "서버 회수", now);

        var card = cardWith(progress, List.of(row));

        assertThat(progress.isFailed()).isFalse();
        assertThat(card.failedReason()).isEqualTo("DECOMMISSIONED");
        assertThat(card.failedMessageKey()).isEqualTo("provisioning.os.install.progress.failed.decommissioned");
        assertThat(card.served()).isFalse();
        assertThat(card.remainingMinutes()).isNull();
        assertThat(card.readinessGrade()).isNull();
    }

    @Test
    @DisplayName("완료 행(E4-1-a-4) — served false · completed true · 완료 시각 · ComputerName · OS · 드라이버 · 문제 장치 목록 · 종단이면 provisioningCompleted · 잔여 null")
    void completedRow_cardShowsCompletion() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now);
        ProvisioningHistory row = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), now.minusMinutes(30));
        ledger.closeSucceeded(row, new WindowsInstallLedger.Completion("SPV-14174000", "Windows Server 2025 10.0.26100",
                47, 2, List.of("Unknown device (ACPI\\INT34C6)", "PCI Simple Communications Controller"), null, null, null), now.minusMinutes(2));
        progress.markCompleted(now.minusMinutes(2));

        var card = cardWith(progress, List.of(row));

        assertThat(card.served()).isFalse();
        assertThat(card.completed()).isTrue();
        assertThat(card.servedAt()).isEqualTo(now.minusMinutes(30));
        assertThat(card.completedAt()).isEqualTo(now.minusMinutes(2));
        assertThat(((GuestServerDetailResponse.WindowsInstall) card.detail()).computerName()).isEqualTo("SPV-14174000");
        assertThat(((GuestServerDetailResponse.WindowsInstall) card.detail()).osVersion()).isEqualTo("Windows Server 2025 10.0.26100");
        assertThat(((GuestServerDetailResponse.WindowsInstall) card.detail()).driversAdded()).isEqualTo(47);
        assertThat(((GuestServerDetailResponse.WindowsInstall) card.detail()).problemDeviceCount()).isEqualTo(2);
        assertThat(((GuestServerDetailResponse.WindowsInstall) card.detail()).problemDevices()).hasSize(2);
        assertThat(card.remainingMinutes()).isNull();
        assertThat(card.failedReason()).isNull();
        assertThat(card.provisioningCompleted()).isTrue();
        assertThat(card.nextPhase()).isNull();
    }

    @Test
    @DisplayName("완료 뒤 다음 소유 phase 로 전진한 게스트 — provisioningCompleted false · nextPhase = 커서 phase")
    void completedRow_nextPhase() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now);
        ProvisioningHistory row = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), now.minusMinutes(30));
        ledger.closeSucceeded(row, new WindowsInstallLedger.Completion("SPV-1", null, 0, 0, List.of(), null, null, null), now.minusMinutes(2));
        progress.advanceToEntry(ProvisioningPhaseStep.entryOf(ProvisioningPhase.TESTING), now.minusMinutes(2));

        var card = cardWith(progress, List.of(row));

        assertThat(card.completed()).isTrue();
        assertThat(card.provisioningCompleted()).isFalse();
        assertThat(card.nextPhase()).isEqualTo(ProvisioningPhase.TESTING);
    }

    private ProvisioningHistory completedRow(ProvisioningProgress progress, LocalDateTime completedAt) {
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now.minusMinutes(30));
        ProvisioningHistory row = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), now.minusMinutes(30));
        ledger.closeSucceeded(row, new WindowsInstallLedger.Completion("SPV-1", null, 0, 0, List.of(), null, null, null), completedAt);
        progress.advanceToEntry(ProvisioningPhaseStep.OS_SETTING, completedAt);
        return row;
    }

    @Test
    @DisplayName("교차 검증 CV-2 (가) — 완료 뒤 같은 보고의 OS 설정이 실패해도 설치 카드는 완료와 결과를 유지하고, 다음 = OS 설정, 준비도는 계산하지 않는다")
    void completedThenOsSettingFailed_staysCompleted() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        LocalDateTime reportedAt = now.minusMinutes(2);
        ProvisioningHistory row = completedRow(progress, reportedAt);
        ProvisioningHistory setting = ProvisioningHistory.instant(server, ProvisioningPhaseStep.OS_SETTING,
                com.example.serverprovision.execution.enums.ProvisioningStatus.FAILED, "{}", reportedAt);
        progress.markFailed(reportedAt);

        var card = cardWith(progress, List.of(row, setting));

        assertThat(card.completed()).isTrue();
        assertThat(card.completedAt()).isEqualTo(reportedAt);
        assertThat(card.failedReason()).isNull();
        assertThat(card.readinessGrade()).isNull();
        assertThat(card.provisioningCompleted()).isFalse();
        assertThat(card.nextPhase()).isEqualTo(ProvisioningPhase.OS_SETTING);
        assertThat(((GuestServerDetailResponse.WindowsInstall) card.detail()).computerName()).isEqualTo("SPV-1");
        org.mockito.Mockito.verify(executor, org.mockito.Mockito.never()).readiness(any(), any());
    }

    @Test
    @DisplayName("교차 검증 CV-2 (나) — 같은 보고로 OS 설정까지 성공해 종단해도 '다음' 은 OS 설정이고 '마지막 단계였습니다' 가 아니다")
    void completedThenOsSettingSucceeded_nextIsOsSetting() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        LocalDateTime reportedAt = now.minusMinutes(2);
        ProvisioningHistory row = completedRow(progress, reportedAt);
        ProvisioningHistory setting = ProvisioningHistory.instant(server, ProvisioningPhaseStep.OS_SETTING,
                com.example.serverprovision.execution.enums.ProvisioningStatus.SUCCEEDED, "{}", reportedAt);
        progress.markCompleted(reportedAt);

        var card = cardWith(progress, List.of(row, setting));

        assertThat(card.provisioningCompleted()).isFalse();
        assertThat(card.nextPhase()).isEqualTo(ProvisioningPhase.OS_SETTING);
    }

    @Test
    @DisplayName("교차 검증 CV-2 (다) — 재시도 뒤 새 설치 행이 열리기 전에 실패하면 지난 시도의 실패 사유를 보이지 않는다")
    void retriedThenFailedBeforeNewRow_hidesPreviousReason() {
        given(resolver.resolve(server.getId())).willReturn(Optional.of(resolved(PhaseReadiness.ready())));
        ProvisioningHistory row = ledger.openServed(server, STANDARD, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.DiskSelection.confident(0, "wwn-os", 480103981056L, com.example.serverprovision.execution.engine.windows.WindowsDiskSelection.Basis.INVENTORY_ORDER), now.minusMinutes(40));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.OS_INSTALLING);
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now.minusMinutes(40));
        ledger.failRunning(server, progress, row, com.example.serverprovision.execution.engine.osinstall.OsInstallFailure.REPXE_LOOP, "재진입 6회", now.minusMinutes(20));
        progress.clearFailed(now.minusMinutes(10));
        progress.markFailedManually(now);

        var card = cardWith(progress, List.of(row));

        assertThat(card.failedReason()).isNull();
        assertThat(card.failedMessage()).isNull();
    }
}
