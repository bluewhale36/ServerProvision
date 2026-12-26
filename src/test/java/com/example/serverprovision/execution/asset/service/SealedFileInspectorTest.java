package com.example.serverprovision.execution.asset.service;

import com.example.serverprovision.execution.asset.dto.SealResult;
import com.example.serverprovision.execution.asset.exception.SystemAssetSealFailedException;
import com.example.serverprovision.execution.asset.spi.AssetSlotStatus;
import com.example.serverprovision.execution.asset.spi.SealedFileCondition;
import com.example.serverprovision.execution.asset.vo.SealTarget;
import com.example.serverprovision.execution.asset.vo.SealedFileLocation;
import com.example.serverprovision.global.marker.MarkerContent;
import com.example.serverprovision.global.marker.MarkerLayout;
import com.example.serverprovision.global.marker.service.ProvisionMarkerService;
import com.example.serverprovision.global.security.FileSystemHardener;
import com.example.serverprovision.global.security.config.FileSystemSecurityProperties;
import com.example.serverprovision.management.bios.service.BundleManifestService;
import com.example.serverprovision.management.common.filesystem.exception.BundleExtractionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * E1-I-3-a CP4 — 파일 봉인 판정 부품({@link SealedFileInspector})의 판정 사다리 전수 검증. 진단·TFTP 영역이
 * 공유하는 SSOT 부품이라, 실제 {@link ProvisionMarkerService} 를 임시 디렉토리에 대고 돌려 부재 → 마커부재 →
 * 손상/서명무효 → 해시불일치 → 원본의 순서를 고정한다(마커 손상과 서명 무효는 서로 다른 경로로 같은 판정).
 */
class SealedFileInspectorTest {

    @TempDir
    Path root;

    private ProvisionMarkerService markerService;
    private SealedFileInspector inspector;

    @BeforeEach
    void setUp() {
        markerService = new ProvisionMarkerService();
        ReflectionTestUtils.setField(markerService, "secret", "test-secret-inspector");
        FileSystemHardener hardener = new FileSystemHardener(mock(FileSystemSecurityProperties.class));
        inspector = new SealedFileInspector(markerService, new BundleManifestService(), hardener);
    }

    @Test
    @DisplayName("파일 부재 — present=false, MISSING (봉인/검증 대상 없음)")
    void absentFile_missing() {
        Path asset = root.resolve("absent.efi");   // 생성하지 않음

        AssetSlotStatus status = inspector.inspect(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR);

        assertThat(status.present()).isFalse();
        assertThat(status.condition()).isEqualTo(SealedFileCondition.MISSING);
    }

    @Test
    @DisplayName("해시 캐시 — (mtime,size) 불변이면 캐시된 해시 재사용, invalidateHashCache 로 강제 재해시(대시보드 진입 최적화)")
    void hashCache_reusesUntilInvalidated() throws IOException {
        Path asset = root.resolve("kernel.img");
        Files.writeString(asset, "AAAA");
        inspector.seal(new SealTarget(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR, "TEST", 0, "kernel.img"));   // "AAAA" 기준 봉인 + 캐시 채움
        FileTime sealedMtime = Files.getLastModifiedTime(asset);

        // 같은 길이로 내용만 바꾸고 mtime 을 봉인 시점으로 되돌린다(mtime 보존 변조) — (mtime,size) 지문이 동일해진다.
        Files.writeString(asset, "BBBB");
        Files.setLastModifiedTime(asset, sealedMtime);

        // 캐시 적중 → 옛 "AAAA" 해시 재사용 → 여전히 ORIGINAL(캐시가 실제로 쓰였다는 증거 — 없으면 재해시로 TAMPERED).
        assertThat(inspector.inspect(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR).condition())
                .isEqualTo(SealedFileCondition.ORIGINAL);

        // 재검사 = 캐시 무효화 → 재해시 → mtime 보존 변조까지 감지.
        inspector.invalidateHashCache();
        assertThat(inspector.inspect(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR).condition())
                .isEqualTo(SealedFileCondition.TAMPERED);
    }

    @Test
    @DisplayName("마커 부재 — 파일은 있으나 봉인 전이라 MARKER_MISSING (기준선 미설정)")
    void noMarker_markerMissing() throws IOException {
        Path asset = Files.writeString(root.resolve("a.efi"), "boot-bytes");

        AssetSlotStatus status = inspector.inspect(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR);

        assertThat(status.present()).isTrue();
        assertThat(status.condition()).isEqualTo(SealedFileCondition.MARKER_MISSING);
    }

    @Test
    @DisplayName("마커 손상(파싱 불가) — 마커를 읽을 수 없어 SIGNATURE_INVALID")
    void corruptMarker_signatureInvalid() throws IOException {
        Path asset = Files.writeString(root.resolve("a.efi"), "boot-bytes");
        inspector.seal(new SealTarget(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR, "TEST", 0L, "a.efi"));
        Path marker = markerService.resolveMarkerFile(asset, MarkerLayout.SIDECAR);
        Files.writeString(marker, "{ not-valid-json");

        assertThat(inspector.inspect(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR).condition())
                .isEqualTo(SealedFileCondition.SIGNATURE_INVALID);
    }

    @Test
    @DisplayName("서명 무효(파싱 가능하나 서명 불일치) — 해시 검증 전에 SIGNATURE_INVALID 로 먼저 걸린다")
    void tamperedSignature_signatureInvalid() {
        Path asset = writeAsset("a.efi", "boot-bytes");
        // 파싱은 되지만 서명이 서버 키로 재계산한 값과 다른 마커 — verifySignature 가 false.
        MarkerContent forged = new MarkerContent(
                "TEST", 0L, Map.of("filename", "a.efi"), Instant.now(), "deadbeef", "forged-signature");
        markerService.write(asset, MarkerLayout.SIDECAR, forged);

        assertThat(inspector.inspect(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR).condition())
                .isEqualTo(SealedFileCondition.SIGNATURE_INVALID);
    }

    @Test
    @DisplayName("해시 불일치 — 봉인 후 자산 바이트가 바뀌면 TAMPERED (서명은 유효)")
    void modifiedAfterSeal_tampered() throws IOException {
        Path asset = Files.writeString(root.resolve("a.efi"), "boot-bytes-v1");
        inspector.seal(new SealTarget(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR, "TEST", 0L, "a.efi"));
        Files.writeString(asset, "TAMPER", StandardOpenOption.APPEND);

        assertThat(inspector.inspect(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR).condition())
                .isEqualTo(SealedFileCondition.TAMPERED);
    }

    @Test
    @DisplayName("원본 — 봉인 직후 검증은 같은 해시로 정합해 ORIGINAL (크기·present 동반)")
    void sealedThenInspect_original() throws IOException {
        Path asset = Files.writeString(root.resolve("a.efi"), "boot-bytes-v1");

        boolean sealed = inspector.seal(new SealTarget(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR, "TEST", 0L, "a.efi"));

        assertThat(sealed).isTrue();
        AssetSlotStatus status = inspector.inspect(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR);
        assertThat(status.present()).isTrue();
        assertThat(status.condition()).isEqualTo(SealedFileCondition.ORIGINAL);
        assertThat(status.sizeBytes()).isEqualTo("boot-bytes-v1".getBytes(StandardCharsets.UTF_8).length);
    }

    private Path writeAsset(String name, String content) {
        try {
            return Files.writeString(root.resolve(name), content);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("HF60 표지 폴더 자리 — 표지는 표지 폴더에 생기고 본체 폴더에는 아무것도 생기지 않는다. 봉인 뒤 검증은 ORIGINAL")
    void markerInOtherDirectory_sealsWithoutTouchingBodyDirectory() throws IOException {
        Path bodyDir = Files.createDirectory(root.resolve("tftp"));
        Path markerDir = Files.createDirectory(root.resolve("markers"));
        Path asset = Files.writeString(bodyDir.resolve("boot.ipxe"), "#!ipxe\nchain http://pxe.example/boot\n");
        SealedFileLocation location = SealedFileLocation.markerIn(asset, markerDir);

        assertThat(inspector.inspect(location, MarkerLayout.SIDECAR).condition()).isEqualTo(SealedFileCondition.MARKER_MISSING);
        assertThat(inspector.seal(new SealTarget(location, MarkerLayout.SIDECAR, "TEST", 0L, "boot.ipxe"))).isTrue();

        try (var files = Files.list(bodyDir)) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactly("boot.ipxe");
        }
        assertThat(markerDir.resolve("boot.ipxe.provision.json")).exists();
        assertThat(inspector.inspect(location, MarkerLayout.SIDECAR).condition()).isEqualTo(SealedFileCondition.ORIGINAL);
    }

    @Test
    @DisplayName("HF60 표지 폴더 자리 — 본체 폴더가 쓰기 금지여도 봉인되고, 본체가 바뀌면 TAMPERED 다")
    void markerInOtherDirectory_readOnlyBodyDirectory() throws IOException {
        Path bodyDir = Files.createDirectory(root.resolve("tftp-ro"));
        Path markerDir = Files.createDirectory(root.resolve("markers-ro"));
        Path asset = Files.writeString(bodyDir.resolve("ipxe.efi"), "efi-bytes-v1");
        SealedFileLocation location = SealedFileLocation.markerIn(asset, markerDir);
        org.junit.jupiter.api.Assumptions.assumeTrue(bodyDir.toFile().setWritable(false), "폴더 권한을 바꿀 수 없는 파일 시스템");
        try {
            assertThat(inspector.seal(new SealTarget(location, MarkerLayout.SIDECAR, "TEST", 0L, "ipxe.efi"))).isTrue();
            assertThat(inspector.inspect(location, MarkerLayout.SIDECAR).condition()).isEqualTo(SealedFileCondition.ORIGINAL);

            Files.writeString(asset, "efi-bytes-v2-longer");   // 파일 자체의 쓰기 권한은 남아 있어 내용을 바꿀 수 있다
            assertThat(inspector.inspect(location, MarkerLayout.SIDECAR).condition()).isEqualTo(SealedFileCondition.TAMPERED);
        } finally {
            bodyDir.toFile().setWritable(true);
        }
    }

    @Test
    @DisplayName("HF60 본체 옆 자리 — 본체 경로와 표지 기준 경로가 같다(종전 동작). 표지 폴더 자리는 폴더 안의 같은 파일 이름이다")
    void location_factories() {
        Path body = root.resolve("a.efi");

        assertThat(SealedFileLocation.beside(body).markerAnchor()).isEqualTo(body);
        assertThat(SealedFileLocation.markerIn(body, root.resolve("m")))
                .isEqualTo(new SealedFileLocation(body, root.resolve("m").resolve("a.efi")));
    }

    // ── HF77 : 봉인 실패는 파일 이름만 말하고, 구획 봉인은 실패한 파일을 건너 끝까지 간다 ──────────

    /** 표지 자리에 폴더를 두어 표지 쓰기가 실패하게 한다. */
    private SealTarget unwritableTarget(String filename) throws IOException {
        Path asset = Files.writeString(root.resolve(filename), "bytes-" + filename);
        Files.createDirectory(markerService.resolveMarkerFile(asset, MarkerLayout.SIDECAR));
        return new SealTarget(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR, "TEST", 0L, filename);
    }

    private SealTarget target(String filename) throws IOException {
        Path asset = Files.writeString(root.resolve(filename), "bytes-" + filename);
        return new SealTarget(SealedFileLocation.beside(asset), MarkerLayout.SIDECAR, "TEST", 0L, filename);
    }

    @Test
    @DisplayName("HF77 봉인 실패 — 표지를 쓰지 못하면 파일 이름만 담은 예외. 서버 경로와 표지 엔진의 문장은 나가지 않는다")
    void seal_markerWriteFails_filenameOnly() throws IOException {
        SealTarget broken = unwritableTarget("b.efi");

        assertThatThrownBy(() -> inspector.seal(broken))
                .isInstanceOf(SystemAssetSealFailedException.class)
                .hasMessage("무결성을 봉인하지 못했습니다. 파일: b.efi")
                .hasMessageNotContaining(root.toString())
                .hasMessageNotContaining("marker");
    }

    @Test
    @DisplayName("HF77 구획 봉인 — 가운데 파일이 실패해도 뒤 파일까지 봉인하고, 실패한 이름과 없는 파일 수를 돌려준다")
    void sealAll_continuesPastFailure() throws IOException {
        SealTarget first = target("a.efi");
        SealTarget broken = unwritableTarget("b.efi");
        SealTarget absent = new SealTarget(SealedFileLocation.beside(root.resolve("none.efi")), MarkerLayout.SIDECAR, "TEST", 0L, "none.efi");
        SealTarget last = target("d.efi");

        SealResult result = inspector.sealAll(List.of(first, broken, absent, last));

        assertThat(result).isEqualTo(new SealResult(2, 1, List.of("b.efi")));
        assertThat(inspector.inspect(first.location(), MarkerLayout.SIDECAR).condition()).isEqualTo(SealedFileCondition.ORIGINAL);
        assertThat(inspector.inspect(last.location(), MarkerLayout.SIDECAR).condition()).isEqualTo(SealedFileCondition.ORIGINAL);
    }

    @Test
    @DisplayName("HF77 구획 봉인 — 폴더 자산을 읽지 못해도 멈추지 않고 뒤 파일까지 봉인한다. 실패 문장에 서버 경로가 없다")
    void sealAll_continuesPastUnreadableFolder() throws IOException {
        Path repo = Files.createDirectory(root.resolve("repo"));
        BundleManifestService failing = mock(BundleManifestService.class);
        given(failing.compute(repo)).willThrow(new BundleExtractionException("파일 해시를 계산하지 못했습니다: " + repo));
        SealedFileInspector withUnreadableFolder = new SealedFileInspector(
                markerService, failing, new FileSystemHardener(mock(FileSystemSecurityProperties.class)));
        SealTarget folder = new SealTarget(SealedFileLocation.beside(repo), MarkerLayout.IN_TREE, "TEST", 0L, "repo");
        SealTarget last = target("d.efi");

        assertThatThrownBy(() -> withUnreadableFolder.seal(folder))
                .isInstanceOf(SystemAssetSealFailedException.class)
                .hasMessage("무결성을 봉인하지 못했습니다. 파일: repo")
                .hasMessageNotContaining(root.toString());
        assertThat(withUnreadableFolder.sealAll(List.of(folder, last))).isEqualTo(new SealResult(1, 0, List.of("repo")));
        assertThat(withUnreadableFolder.inspect(last.location(), MarkerLayout.SIDECAR).condition()).isEqualTo(SealedFileCondition.ORIGINAL);
    }

    @Test
    @DisplayName("HF77 조회 — 읽지 못하는 자산은 예외가 아니라 '읽기 실패' 판정이다(화면이 500 이 되면 봉인 결과 알림도 사라진다)")
    void inspect_unreadable_isVerdictNotException() throws IOException {
        Path repo = Files.createDirectory(root.resolve("repo"));
        BundleManifestService failing = mock(BundleManifestService.class);
        given(failing.compute(repo)).willThrow(new BundleExtractionException("파일 해시를 계산하지 못했습니다: " + repo));
        SealedFileInspector withUnreadableFolder = new SealedFileInspector(
                markerService, failing, new FileSystemHardener(mock(FileSystemSecurityProperties.class)));

        AssetSlotStatus status = withUnreadableFolder.inspect(SealedFileLocation.beside(repo), MarkerLayout.IN_TREE);

        assertThat(status.condition()).isEqualTo(SealedFileCondition.UNREADABLE);
        assertThat(status.condition().label()).isEqualTo("읽기 실패");
        assertThat(status.condition().healthy()).isFalse();
        assertThat(status.present()).isFalse();
    }

    @Test
    @DisplayName("HF77 구획 봉인 — 실패가 없으면 실패 목록이 비어 있다")
    void sealAll_noFailure() throws IOException {
        assertThat(inspector.sealAll(List.of(target("a.efi"), target("b.efi")))).isEqualTo(new SealResult(2, 0, List.of()));
    }
}
