package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.osinstall.InstallDisk;
import com.example.serverprovision.execution.engine.osinstall.InstallDiskSelection;
import com.example.serverprovision.execution.engine.osinstall.InstallMedia;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.execution.engine.osinstall.LinuxInstallReadinessResolver;
import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.engine.ubuntu.autoinstall.UbuntuAutoinstallFixtures;
import com.example.serverprovision.execution.engine.ubuntu.autoinstall.UbuntuAutoinstallRenderer;
import com.example.serverprovision.execution.engine.ubuntu.config.UbuntuInstallProperties;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.installtree.enums.InstallMediaLayout;
import com.example.serverprovision.execution.installtree.service.InstallTreeManager;
import com.example.serverprovision.execution.installtree.vo.InstallTree;
import com.example.serverprovision.execution.installtree.vo.TreeAcquisition;
import com.example.serverprovision.execution.installtree.vo.TreeRelease;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.management.os.enums.OSName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * E4-1-c-4 — Ubuntu 설치기: 공통 흐름(LinuxTreeInstaller) 위에서 Ubuntu 매체 배치로 트리를 확보하고, 판(YY.MM)이 맞으면 seed 를 렌더해
 * casper 체인을 낸다. 착수 기록, 설치 중일 때만 seed, 뒷정리(토큰 회수 · 트리 반납).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UbuntuInstallerTest {

    private static final String REENTRY = "http://10.0.0.7:8080/api/pxe/v1/boot?mac=aa";
    private static final long ISO = 31L;
    private static final InstallMedia MEDIA = new InstallMedia(ISO, OSName.UBUNTU_24_04, "24.04.1", "Ubuntu 24.04.1");
    private static final InstallDisk DISK = new InstallDisk("wwn-0x600508e000000000");

    @Mock UbuntuInstallReadinessResolver resolver;
    @Mock InstallTreeManager treeManager;
    @Mock ProvisioningHistoryRecorder recorder;
    @Mock ProvisioningHistoryRepository historyRepository;
    @Mock com.example.serverprovision.execution.repository.GuestServerDetailRepository detailRepository;

    private final UbuntuInstallTokenRegistry tokenRegistry = new UbuntuInstallTokenRegistry("http://10.0.0.7:8080");
    private final GuestServer guest = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    private UbuntuInstaller installer;
    private ProvisioningHistory openRow;

    @BeforeEach
    void setUp() {
        UbuntuInstallLedger ledger = new UbuntuInstallLedger(recorder, historyRepository, new ObjectMapper());
        installer = new UbuntuInstaller(resolver, treeManager, ledger,
                new UbuntuInstallTimeoutPolicy(Duration.ofMinutes(60), 5, Duration.ofMinutes(30)), tokenRegistry,
                new UbuntuInstallProperties("http://kr.archive.ubuntu.com/ubuntu"), detailRepository);
        given(recorder.openRunning(any(), any(), any(), any())).willAnswer(inv -> {
            openRow = ProvisioningHistory.openRunning(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2), inv.getArgument(3));
            return openRow;
        });
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeAndStatusOrderByCreatedAtDesc(
                eq(guest.getId()), eq(ProvisioningPhaseStep.OS_INSTALLING), eq(ProvisioningStatus.RUNNING)))
                .willAnswer(inv -> Optional.ofNullable(openRow).filter(r -> r.getStatus() == ProvisioningStatus.RUNNING));
        given(resolver.resolve(guest.getId())).willReturn(Optional.of(new LinuxInstallReadinessResolver.Resolved<UbuntuInstallTarget>(
                new InstallResolution.Ready<UbuntuInstallTarget>(UbuntuAutoinstallFixtures.basic(), MEDIA),
                PhaseReadiness.ready(), new InstallDiskSelection.Selection.Confident(DISK))));
    }

    private static ProvisioningProgress awaitingBoot() {
        ProvisioningProgress p = ProvisioningProgress.builder().id(UUID.randomUUID())
                .currentStep(ProvisioningPhaseStep.OS_INSTALLING).lastTransitionAt(LocalDateTime.now()).build();
        p.start(LocalDateTime.now());
        return p;
    }

    private static UUID tokenIn(String script) {
        String marker = "/api/pxe/v1/ubuntu/";
        int at = script.indexOf(marker) + marker.length();
        return UUID.fromString(script.substring(at, at + 36));
    }

    private void treeReady(String isoVersion) {
        given(treeManager.acquire(ISO, guest.getId(), InstallMediaLayout.UBUNTU_LIVE_SERVER)).willReturn(TreeAcquisition.ready(
                new InstallTree(Path.of("/srv/trees/iso-31"), new TreeRelease("Ubuntu", isoVersion), Path.of("/srv/iso/ubuntu.iso"))));
    }

    @Test
    @DisplayName("서빙: Ubuntu 매체 배치로 확보하고 casper 체인(커널 · initrd · url= · seed)을 내며 seed 는 토큰마다 새 instance-id 다")
    void serves_chainAndSeed() {
        treeReady("24.04.5");
        ProvisioningProgress progress = awaitingBoot();

        String script = installer.bootScript(guest, progress, REENTRY);

        UbuntuServing serving = tokenRegistry.currentOf(guest.getId()).orElseThrow();
        assertThat(script).contains("echo [provision] ubuntu install: Ubuntu 24.04.1 (iso 31)")
                .contains("/tree/casper/vmlinuz initrd=initrd ip=dhcp url=")
                .contains("/install.iso autoinstall ds=nocloud-net;s=http://10.0.0.7:8080/api/pxe/v1/ubuntu/")
                .contains("/seed/ root=/dev/ram0 ramdisk_size=1500000 cloud-config-url=/dev/null || goto failed")
                .contains("/tree/casper/initrd || goto failed");
        assertThat(serving.seed().userData()).contains("uri: http://kr.archive.ubuntu.com/ubuntu")
                .contains("readlink -f /dev/disk/by-id/" + DISK.byIdName())
                .contains(UbuntuAutoinstallRenderer.DISK_PLACEHOLDER);
        assertThat(serving.seed().metaData()).startsWith("instance-id: spv-");
        assertThat(serving.media()).isEqualTo(MEDIA);
    }

    @Test
    @DisplayName("착수: 서빙 뒤 원장 RUNNING(origin ubuntu-install · iso · targetDisk), 설치 중에만 seed 를 내고 행이 닫히면 내지 않는다")
    void startsAndSeedOnlyWhileInstalling() {
        treeReady("24.04.5");
        ProvisioningProgress progress = awaitingBoot();
        String script = installer.bootScript(guest, progress, REENTRY);
        UUID token = tokenIn(script);
        assertThat(installer.seedWhileInstalling(token)).isEmpty();   // 착수 기록 전

        installer.onBootScriptServed(guest, progress, LocalDateTime.now());

        assertThat(openRow.getStatusMeta()).contains("\"origin\":\"ubuntu-install\"").contains("\"targetDisk\":\"" + DISK.byIdName() + "\"");
        assertThat(installer.seedWhileInstalling(token)).isPresent();

        installer.onHalted(guest, progress, com.example.serverprovision.execution.engine.phase.PhaseHaltCause.DECOMMISSIONED,
                LocalDateTime.now());
        assertThat(openRow.getStatusMeta()).contains("\"reason\":\"DECOMMISSIONED\"").contains("\"detail\":\"서버 회수\"");
        assertThat(installer.seedWhileInstalling(token)).isEmpty();
        verify(treeManager).releaseHolder(guest.getId());
    }

    @Test
    @DisplayName("판이 다르면(24.10 ISO 를 24.04 정의서에) 트리를 반납하고 TREE_RELEASE_MISMATCH 로 실패한다")
    void releaseMismatch_fails() {
        treeReady("24.10");
        ProvisioningProgress progress = awaitingBoot();

        assertThat(installer.bootScript(guest, progress, REENTRY)).contains("ubuntu install FAILED (TREE_RELEASE_MISMATCH)");
        assertThat(progress.isFailed()).isTrue();
        verify(treeManager).release(ISO, guest.getId());
        assertThat(tokenRegistry.currentOf(guest.getId())).isEmpty();
    }

    @Test
    @DisplayName("트리를 푸는 중이면 기다리고 착수가 아니다, 할당이 사라졌으면 ubuntu install target missing")
    void preparingOrMissing_holds() {
        given(treeManager.acquire(ISO, guest.getId(), InstallMediaLayout.UBUNTU_LIVE_SERVER)).willReturn(TreeAcquisition.preparing());
        ProvisioningProgress progress = awaitingBoot();
        assertThat(installer.bootScript(guest, progress, REENTRY)).contains("ubuntu install tree preparing");
        installer.onBootScriptServed(guest, progress, LocalDateTime.now());
        verify(recorder, never()).openRunning(any(), any(), any(), any());

        given(resolver.resolve(guest.getId())).willReturn(Optional.empty());
        assertThat(installer.bootScript(guest, awaitingBoot(), REENTRY)).contains("ubuntu install target missing");
    }
}
