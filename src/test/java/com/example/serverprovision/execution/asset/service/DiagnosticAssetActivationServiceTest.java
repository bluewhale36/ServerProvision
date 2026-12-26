package com.example.serverprovision.execution.asset.service;

import com.example.serverprovision.execution.asset.dto.response.SystemAssetSlotResponse;
import com.example.serverprovision.execution.asset.enums.DiagnosticAsset;
import com.example.serverprovision.execution.asset.exception.DiagnosticAssetNotReplaceableException;
import com.example.serverprovision.execution.asset.exception.DiagnosticAssetReplaceEmptyException;
import com.example.serverprovision.execution.asset.exception.SystemAssetSealFailedException;
import com.example.serverprovision.execution.asset.exception.SystemAssetServingDisabledException;
import com.example.serverprovision.execution.config.PxeAssetsProperties;
import com.example.serverprovision.global.asset.AtomicAssetSwap;
import com.example.serverprovision.global.history.AssetHistoryService;
import com.example.serverprovision.global.history.AssetVersionKey;
import com.example.serverprovision.global.history.exception.AssetVersionArchiveFailedException;
import com.example.serverprovision.global.history.exception.AssetVersionNotFoundException;
import com.example.serverprovision.global.marker.IntegrityStatus;
import com.example.serverprovision.global.marker.service.ProvisionMarkerService;
import com.example.serverprovision.global.security.FileSystemHardener;
import com.example.serverprovision.global.security.config.FileSystemSecurityProperties;
import com.example.serverprovision.management.bios.service.BundleManifestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * E1-I-2-b-2 CP4 — 활성화 서비스(교체 + 롤백 + 공용 코어) 검증. 실제 마커 엔진을 임시 디렉토리에 대고 돌려
 * 활성화 후 무결성이 즉시 ORIGINAL 로 재봉인됨을 실증한다. 이력 저장소는 mock — 아카이브·openVersion·remove
 * 배선과 fail-closed(아카이브 실패 → 스왑 중단)를 확인한다.
 */
class DiagnosticAssetActivationServiceTest {

    @TempDir
    Path root;
    @TempDir
    Path store;   // 롤백 버전 소스 파일 스테이징(자산 루트 밖)

    @SuppressWarnings("unchecked")
    private final ObjectProvider<PxeAssetsProperties> propertiesProvider = mock(ObjectProvider.class);

    private DiagnosticAssetIntegrityService integrityService;
    private AssetHistoryService historyService;
    private DiagnosticAssetActivationService activationService;

    @BeforeEach
    void setUp() throws IOException {
        ProvisionMarkerService markerService = new ProvisionMarkerService();
        ReflectionTestUtils.setField(markerService, "secret", "test-secret-e1i2b2");
        FileSystemHardener hardener = new FileSystemHardener(mock(FileSystemSecurityProperties.class));
        SealedFileInspector inspector = new SealedFileInspector(markerService, new BundleManifestService(), hardener);
        integrityService = new DiagnosticAssetIntegrityService(propertiesProvider, inspector);
        historyService = mock(AssetHistoryService.class);
        // 부품 추출(E1-I-3-c) — 활성화 코어의 중간 3단(archive→ATOMIC_MOVE→권한)이 AtomicAssetSwap 으로 이관됐다.
        // 진단 동작 보존이 목적이라 실제 부품을 같은 historyService/hardener 로 배선해 기존 검증을 그대로 통과시킨다.
        AtomicAssetSwap atomicAssetSwap = new AtomicAssetSwap(historyService, hardener);
        activationService = new DiagnosticAssetActivationService(integrityService, historyService, atomicAssetSwap);
        given(propertiesProvider.getIfAvailable())
                .willReturn(new PxeAssetsProperties(root.toString(), "http://localhost:7777"));
        stageSingleFiles();
    }

    // ── 교체(replace) — E1-I-2-a 회귀 ────────────────────────────────────────

    @Test
    @DisplayName("교체 — 디스크 내용 갱신 + 자동 재봉인 → ORIGINAL")
    void replace_swapsAndReseals() throws IOException {
        sealBaseline();
        MultipartFile upload = file("vmlinuz-lts", "NEW-KERNEL-BYTES-v2");

        activationService.replace(DiagnosticAsset.VMLINUZ, upload);

        assertThat(Files.readString(root.resolve("vmlinuz-lts"))).isEqualTo("NEW-KERNEL-BYTES-v2");
        assertThat(slot(DiagnosticAsset.VMLINUZ).statusLabel())
                .isEqualTo(IntegrityStatus.ORIGINAL.getDisplayMessage());
    }

    @Test
    @DisplayName("드리프트 슬롯 교체 — 새 파일이 기준이 되어 ORIGINAL 복구")
    void replace_driftedSlot_recovers() throws IOException {
        sealBaseline();
        Files.writeString(root.resolve("modloop-lts"), "TAMPER", StandardOpenOption.APPEND);
        assertThat(slot(DiagnosticAsset.MODLOOP).statusLabel())
                .isEqualTo(IntegrityStatus.TAMPERED.getDisplayMessage());

        activationService.replace(DiagnosticAsset.MODLOOP, file("modloop-lts", "REBUILT-MODLOOP"));

        assertThat(slot(DiagnosticAsset.MODLOOP).statusLabel())
                .isEqualTo(IntegrityStatus.ORIGINAL.getDisplayMessage());
    }

    @Test
    @DisplayName("원자성 — 활성화 후 임시 파일 잔존 0")
    void activate_leavesNoTempFile() throws IOException {
        activationService.replace(DiagnosticAsset.AGENT, file("agent.sh", "#!/bin/sh\necho v2\n"));

        try (Stream<Path> entries = Files.list(root)) {
            assertThat(entries.map(p -> p.getFileName().toString()))
                    .noneMatch(name -> name.contains(".activate-"));
        }
    }

    @Test
    @DisplayName("비대상(apkovl) 교체 → NotReplaceable(409)")
    void replace_notReplaceable_throws() throws IOException {
        Files.writeString(root.resolve("diag.apkovl.tar.gz"), "apkovl");
        assertThatThrownBy(() -> activationService.replace(DiagnosticAsset.APKOVL, file("diag.apkovl.tar.gz", "x")))
                .isInstanceOf(DiagnosticAssetNotReplaceableException.class);
    }

    @Test
    @DisplayName("서빙 비활성 교체 → ServingDisabled(409)")
    void replace_servingDisabled_throws() {
        given(propertiesProvider.getIfAvailable()).willReturn(null);
        assertThatThrownBy(() -> activationService.replace(DiagnosticAsset.VMLINUZ, file("vmlinuz-lts", "x")))
                .isInstanceOf(SystemAssetServingDisabledException.class);
    }

    @Test
    @DisplayName("빈 파일 교체 → ReplaceEmpty(400)")
    void replace_emptyFile_throws() {
        MultipartFile empty = new MockMultipartFile("file", "vmlinuz-lts", "application/octet-stream", new byte[0]);
        assertThatThrownBy(() -> activationService.replace(DiagnosticAsset.VMLINUZ, empty))
                .isInstanceOf(DiagnosticAssetReplaceEmptyException.class);
    }

    @Test
    @DisplayName("sealOne — 지정 슬롯만 봉인(다른 슬롯 마커 미생성)")
    void sealOne_onlyTargetSlot() {
        boolean sealed = integrityService.sealOne(DiagnosticAsset.VMLINUZ, root);

        assertThat(sealed).isTrue();
        assertThat(slot(DiagnosticAsset.VMLINUZ).statusLabel())
                .isEqualTo(IntegrityStatus.ORIGINAL.getDisplayMessage());
        assertThat(slot(DiagnosticAsset.INITRAMFS).statusLabel())
                .isEqualTo(IntegrityStatus.MARKER_MISSING.getDisplayMessage());
    }

    @Test
    @DisplayName("교체 — 스왑 전 현재(옛) 버전을 이력에 위임(키·시점 검증)")
    void replace_archivesCurrentVersionBeforeSwap() throws IOException {
        sealBaseline();
        AtomicReference<String> seenAtArchive = new AtomicReference<>();
        given(historyService.archive(any(), any())).willAnswer(inv -> {
            seenAtArchive.set(Files.readString(inv.getArgument(1, Path.class)));   // 아카이브 시점 파일 = 옛 버전
            return Optional.empty();
        });

        activationService.replace(DiagnosticAsset.VMLINUZ, file("vmlinuz-lts", "NEW-KERNEL-v9"));

        assertThat(seenAtArchive.get()).isEqualTo("kernel-v1");                       // 아카이브는 스왑 전(옛 내용)
        assertThat(Files.readString(root.resolve("vmlinuz-lts"))).isEqualTo("NEW-KERNEL-v9");  // 디스크는 스왑 후
        ArgumentCaptor<AssetVersionKey> keyCaptor = ArgumentCaptor.forClass(AssetVersionKey.class);
        verify(historyService).archive(keyCaptor.capture(), any());
        assertThat(keyCaptor.getValue()).isEqualTo(new AssetVersionKey("DIAGNOSTIC", "vmlinuz-lts"));
    }

    @Test
    @DisplayName("교체 — 아카이브 실패 → 스왑 중단(디스크 옛 버전 유지)")
    void replace_archiveFailure_abortsSwap() throws IOException {
        given(historyService.archive(any(), any()))
                .willThrow(new AssetVersionArchiveFailedException("아카이브 실패", new IOException("boom")));

        assertThatThrownBy(() -> activationService.replace(DiagnosticAsset.VMLINUZ, file("vmlinuz-lts", "NEW")))
                .isInstanceOf(AssetVersionArchiveFailedException.class);

        assertThat(Files.readString(root.resolve("vmlinuz-lts"))).isEqualTo("kernel-v1");   // 스왑 미실행
    }

    // ── 롤백(rollback) — E1-I-2-b-2 신규 ─────────────────────────────────────

    @Test
    @DisplayName("롤백 — 선택 버전 바이트로 활성본 갱신 + 현재본 archive + 재봉인 + 버전 제거")
    void rollback_restoresVersion() throws IOException {
        sealBaseline();
        AssetVersionKey key = new AssetVersionKey("DIAGNOSTIC", "vmlinuz-lts");
        Path versionFile = Files.writeString(store.resolve("archived-v3"), "KERNEL-v3-RESTORED");
        given(historyService.openVersion(key, 3L)).willReturn(versionFile);
        AtomicReference<String> archivedContent = new AtomicReference<>();
        given(historyService.archive(any(), any())).willAnswer(inv -> {
            archivedContent.set(Files.readString(inv.getArgument(1, Path.class)));   // archive 시점 = 현재 활성본
            return Optional.empty();
        });

        activationService.rollback(DiagnosticAsset.VMLINUZ, 3L);

        assertThat(Files.readString(root.resolve("vmlinuz-lts"))).isEqualTo("KERNEL-v3-RESTORED");  // 활성본 = 버전 바이트
        assertThat(archivedContent.get()).isEqualTo("kernel-v1");                                    // 현재본이 archive 됨
        assertThat(slot(DiagnosticAsset.VMLINUZ).statusLabel())
                .isEqualTo(IntegrityStatus.ORIGINAL.getDisplayMessage());                            // 재봉인
        verify(historyService).remove(key, 3L);                                                       // 되살린 버전 제거(승격)
    }

    @Test
    @DisplayName("롤백 — 없는/타슬롯 버전 → NotFound(404)")
    void rollback_versionNotFound_throws() {
        AssetVersionKey key = new AssetVersionKey("DIAGNOSTIC", "vmlinuz-lts");
        given(historyService.openVersion(key, 99L)).willThrow(AssetVersionNotFoundException.of(key, 99L));

        assertThatThrownBy(() -> activationService.rollback(DiagnosticAsset.VMLINUZ, 99L))
                .isInstanceOf(AssetVersionNotFoundException.class);
    }

    @Test
    @DisplayName("롤백 — 비대상(apkovl) → NotReplaceable(409)")
    void rollback_notReplaceable_throws() {
        assertThatThrownBy(() -> activationService.rollback(DiagnosticAsset.APKOVL, 1L))
                .isInstanceOf(DiagnosticAssetNotReplaceableException.class);
    }

    @Test
    @DisplayName("롤백 — 서빙 비활성 → ServingDisabled(409)")
    void rollback_servingDisabled_throws() {
        given(propertiesProvider.getIfAvailable()).willReturn(null);
        assertThatThrownBy(() -> activationService.rollback(DiagnosticAsset.VMLINUZ, 1L))
                .isInstanceOf(SystemAssetServingDisabledException.class);
    }

    @Test
    @DisplayName("롤백 — 아카이브 실패 → 스왑 중단(활성본 유지, 버전 미제거)")
    void rollback_archiveFailure_abortsSwap() throws IOException {
        AssetVersionKey key = new AssetVersionKey("DIAGNOSTIC", "vmlinuz-lts");
        Path versionFile = Files.writeString(store.resolve("archived-v3"), "KERNEL-v3-RESTORED");
        given(historyService.openVersion(key, 3L)).willReturn(versionFile);
        given(historyService.archive(any(), any()))
                .willThrow(new AssetVersionArchiveFailedException("아카이브 실패", new IOException("boom")));

        assertThatThrownBy(() -> activationService.rollback(DiagnosticAsset.VMLINUZ, 3L))
                .isInstanceOf(AssetVersionArchiveFailedException.class);

        assertThat(Files.readString(root.resolve("vmlinuz-lts"))).isEqualTo("kernel-v1");   // 스왑 미실행
        verify(historyService, never()).remove(any(), any());                               // 버전 미제거
    }

    // ── HF77 : 파일은 바뀌었는데 다시 봉인이 실패한 경우 ─────────────────────────────────────────

    /** 표지 자리에 폴더를 두어 다시 봉인의 표지 쓰기가 실패하게 한다. */
    private void blockMarkerOf(String filename) throws IOException {
        Files.createDirectory(root.resolve(filename + ".provision.json"));
    }

    @Test
    @DisplayName("HF77 교체 — 다시 봉인이 실패하면 '교체했지만 봉인하지 못했다' 로 알린다. 파일은 새 내용이고 문장에 서버 경로가 없다")
    void replace_resealFails_saysReplacedAndNextAction() throws IOException {
        blockMarkerOf("vmlinuz-lts");

        assertThatThrownBy(() -> activationService.replace(DiagnosticAsset.VMLINUZ, file("vmlinuz-lts", "NEW-KERNEL")))
                .isInstanceOf(SystemAssetSealFailedException.class)
                .hasMessage("자산을 교체했지만 무결성을 봉인하지 못했습니다. 시스템 자산 화면에서 다시 봉인해야 합니다. 파일: vmlinuz-lts")
                .hasMessageNotContaining(root.toString());
        assertThat(Files.readString(root.resolve("vmlinuz-lts"))).isEqualTo("NEW-KERNEL");
    }

    @Test
    @DisplayName("HF77 되돌리기 — 다시 봉인이 실패하면 '되돌렸지만 봉인하지 못했다' 로 알린다. 파일은 이미 그 버전이라 이력에서는 지운다")
    void rollback_resealFails_saysRolledBack() throws IOException {
        blockMarkerOf("vmlinuz-lts");
        AssetVersionKey key = new AssetVersionKey("DIAGNOSTIC", "vmlinuz-lts");
        given(historyService.openVersion(key, 3L)).willReturn(Files.writeString(store.resolve("archived-v3"), "KERNEL-v3"));

        assertThatThrownBy(() -> activationService.rollback(DiagnosticAsset.VMLINUZ, 3L))
                .isInstanceOf(SystemAssetSealFailedException.class)
                .hasMessage("자산을 되돌렸지만 무결성을 봉인하지 못했습니다. 시스템 자산 화면에서 다시 봉인해야 합니다. 파일: vmlinuz-lts");
        assertThat(Files.readString(root.resolve("vmlinuz-lts"))).isEqualTo("KERNEL-v3");
        verify(historyService).remove(key, 3L);
    }

    @Test
    @DisplayName("HF77 되돌리기 — 보관된 버전 파일을 열지 못하면 파일 이름만 말한다(보관 폴더의 경로는 나가지 않는다)")
    void rollback_versionFileUnreadable_filenameOnly() {
        AssetVersionKey key = new AssetVersionKey("DIAGNOSTIC", "vmlinuz-lts");
        given(historyService.openVersion(key, 3L)).willReturn(store.resolve("gone-version"));

        assertThatThrownBy(() -> activationService.rollback(DiagnosticAsset.VMLINUZ, 3L))
                .hasMessage("보관된 버전 파일을 열지 못했습니다. 파일: vmlinuz-lts")
                .hasMessageNotContaining(store.toString());
    }

    // ── 픽스처 ──────────────────────────────────────────────────────────────

    /** 스테이징된 자산 전량을 봉인해 기준선을 세운다 — 부재 슬롯은 sealOne 이 건너뛴다(구 집계 seal() 대체, 집계 봉인은 영역 어댑터로 이관). */
    private void sealBaseline() {
        for (DiagnosticAsset asset : DiagnosticAsset.values()) {
            integrityService.sealOne(asset, root);
        }
    }

    private void stageSingleFiles() throws IOException {
        Files.writeString(root.resolve("vmlinuz-lts"), "kernel-v1");
        Files.writeString(root.resolve("initramfs-lts"), "initramfs-v1");
        Files.writeString(root.resolve("modloop-lts"), "modloop-v1");
        Files.writeString(root.resolve("agent.sh"), "#!/bin/sh\necho v1\n");
    }

    private static MultipartFile file(String filename, String content) {
        return new MockMultipartFile("file", filename, "application/octet-stream",
                content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private SystemAssetSlotResponse slot(DiagnosticAsset asset) {
        return integrityService.loadSlot(asset);   // 단일 슬롯 조회 — 6종 재해시 없이 이 슬롯 현황만
    }
}
