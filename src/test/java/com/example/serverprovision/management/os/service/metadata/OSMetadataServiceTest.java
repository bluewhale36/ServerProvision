package com.example.serverprovision.management.os.service.metadata;

import com.example.serverprovision.global.exception.SaveFailedException;
import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import com.example.serverprovision.management.os.dto.request.ISOCreateRequest;
import com.example.serverprovision.management.os.dto.request.OSMetadataCreateRequest;
import com.example.serverprovision.management.os.dto.request.OSMetadataUpdateRequest;
import com.example.serverprovision.management.os.entity.ISO;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.management.os.exception.DuplicateISOContentException;
import com.example.serverprovision.management.os.exception.DuplicateOSMetadataException;
import com.example.serverprovision.management.os.repository.ISORepository;
import com.example.serverprovision.management.os.repository.OSEnvironmentRepository;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.management.os.repository.OSPackageGroupRepository;
import com.example.serverprovision.global.job.service.BackgroundJobService;
import com.example.serverprovision.global.marker.MarkerLayout;
import com.example.serverprovision.global.marker.service.ProvisionMarkerService;
import com.example.serverprovision.global.marker.IntegrityStatus;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.example.serverprovision.support.IntegrityViolationFixtures.violation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * OSMetadataService 단위 테스트 — plan 규약 "happy 1 + 실패 1" 최소 범위.
 * Repository 는 Mockito 로 가짜 주입한다 (실제 DB 접근 없음).
 */
@ExtendWith(MockitoExtension.class)
class OSMetadataServiceTest {

    @Mock OSMetadataRepository osMetadataRepository;
    @Mock ISORepository isoRepository;
    @Mock OSEnvironmentRepository envRepository;
    @Mock OSPackageGroupRepository grpRepository;
    @Mock ProvisionMarkerService markerService;
    @Mock BackgroundJobService backgroundJobService;
    @Mock com.example.serverprovision.global.security.PathPolicyService pathPolicyService;
    @Mock com.example.serverprovision.global.security.FileSystemHardener fileSystemHardener;
    @Mock com.example.serverprovision.global.trash.TrashLifecycleService trashLifecycleService;
    @Mock com.example.serverprovision.management.os.service.iso.IsoLifecycleService isoLifecycleService;
    @InjectMocks OSMetadataService osMetadataService;
    // R1-4-2 — ISO 등록 흐름이 IsoRegistrationService 로 이동했으므로 등록 시나리오는 본 인스턴스에 위임.
    @InjectMocks com.example.serverprovision.management.os.service.iso.IsoRegistrationService isoRegistrationService;

    @org.junit.jupiter.api.BeforeEach
    void stubSecurity() {
        org.mockito.Mockito.lenient().when(pathPolicyService.assertWritablePath(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(inv -> java.nio.file.Path.of(inv.getArgument(0, String.class)).toAbsolutePath().normalize());
    }

    /**
     * MK3 — TrashLifecycleService mock 의 default 동작. softDelete/restore 가 entity 의 lifecycle 메서드를
     * 명시 호출하도록 stub — 단위 테스트에서 OSMetadataService 의 위임 의도를 검증할 수 있게 한다.
     */
    @org.junit.jupiter.api.BeforeEach
    void stubTrashLifecycle() {
        org.mockito.Mockito.lenient().doAnswer(inv -> {
            Object e = inv.getArgument(0);
            if (e instanceof com.example.serverprovision.global.entity.LifecycleEntity le) {
                le.softDelete();
            }
            return null;
        }).when(trashLifecycleService).softDeleteToTrash(org.mockito.ArgumentMatchers.any());

        org.mockito.Mockito.lenient().doAnswer(inv -> {
            Object e = inv.getArgument(0);
            if (e instanceof com.example.serverprovision.global.entity.LifecycleEntity le) {
                le.restore();
                le.clearTrashed();
            }
            return null;
        }).when(trashLifecycleService).restoreFromTrash(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }


    /** addISO 호출 시 markerService 의 표준 동작을 stub. resolveMarkerFile 은 실제 sidecar 위치를 반환. */
    private void stubMarkerService() {
        given(markerService.resolveMarkerFile(any(), any(MarkerLayout.class)))
                .willAnswer(inv -> {
                    Path resourcePath = inv.getArgument(0);
                    return resourcePath.resolveSibling(resourcePath.getFileName() + ".provision.json");
                });
        given(markerService.computeSignature(any())).willReturn("test-signature");
    }

    @Test
    @DisplayName("create(happy) : 동일 (osName, osVersion) 자원이 0 건이면 새 행을 저장한다 (HF30-1 — 중복 확인 창 제거)")
    void create_whenNotDuplicated_saves() {
        OSMetadataCreateRequest request = new OSMetadataCreateRequest(OSName.ROCKY_LINUX_9, "9.6", "최신 마이너");
        given(osMetadataRepository.findAllByOsNameAndOsVersion(OSName.ROCKY_LINUX_9, "9.6")).willReturn(List.of());
        given(osMetadataRepository.saveAndFlush(any(OSMetadata.class)))
                .willAnswer(inv -> OSMetadata.builder().id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.6").build());

        assertThat(osMetadataService.create(request)).isEqualTo(1L);
        verify(osMetadataRepository).saveAndFlush(argThat(m -> m.getOsName() == OSName.ROCKY_LINUX_9
                && "9.6".equals(m.getOsVersion()) && "최신 마이너".equals(m.getDescription())));
    }

    @Test
    @DisplayName("create(HF30-1) : 동시 등록 경합으로 DB UNIQUE 위반 → DuplicateOSMetadataException(활성 문구)으로 번역 — 500 으로 새지 않는다")
    void create_concurrentRace_translatesToDuplicate() {
        OSMetadataCreateRequest request = new OSMetadataCreateRequest(OSName.ROCKY_LINUX_9, "9.6", null);
        given(osMetadataRepository.findAllByOsNameAndOsVersion(OSName.ROCKY_LINUX_9, "9.6"))
                .willReturn(List.of());   // 경합 상대가 아직 커밋 전 — 검사 통과
        given(osMetadataRepository.saveAndFlush(any(OSMetadata.class)))
                .willThrow(violation(ConstraintKind.UNIQUE));

        assertThatThrownBy(() -> osMetadataService.create(request))
                .isInstanceOf(DuplicateOSMetadataException.class)
                .hasMessage("이미 등록된 OS 버전입니다. Rocky Linux 9.6");
    }

    @Test
    @DisplayName("create(HF75) : 중복이 아닌 무결성 오류는 '이미 등록' 이라고 말하지 않고 저장 실패로 낸다")
    void create_otherViolation_isNotDuplicate() {
        given(osMetadataRepository.findAllByOsNameAndOsVersion(OSName.ROCKY_LINUX_9, "9.6")).willReturn(List.of());
        given(osMetadataRepository.saveAndFlush(any(OSMetadata.class))).willThrow(violation(ConstraintKind.NOT_NULL));

        assertThatThrownBy(() -> osMetadataService.create(new OSMetadataCreateRequest(OSName.ROCKY_LINUX_9, "9.6", null)))
                .isInstanceOf(SaveFailedException.class).hasMessage("저장하지 못했습니다. 다시 시도해도 같으면 관리자가 시스템 로그를 확인해야 합니다.");
    }

    @Test
    @DisplayName("create(HF30-1) : Deprecated 동일키 → 'Deprecated 를 해제' 안내 (종전에는 창의 [그래도 등록] 이 항상 실패)")
    void create_deprecatedDuplicate_guidesUndeprecate() {
        OSMetadataCreateRequest request = new OSMetadataCreateRequest(OSName.ROCKY_LINUX_9, "9.6", null);
        given(osMetadataRepository.findAllByOsNameAndOsVersion(OSName.ROCKY_LINUX_9, "9.6"))
                .willReturn(List.of(OSMetadata.builder().id(7L).osName(OSName.ROCKY_LINUX_9).osVersion("9.6")
                        .isEnabled(true).isDeprecated(true).isDeleted(false).build()));

        assertThatThrownBy(() -> osMetadataService.create(request))
                .isInstanceOf(DuplicateOSMetadataException.class)
                .hasMessage("사용 중단 권고 상태인 같은 OS 버전이 있습니다(Rocky Linux 9.6). 목록에서 사용 중단 권고를 해제해야 합니다.");
        verify(osMetadataRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("create(fail) : 순수 ACTIVE 자원만 충돌하면 DuplicateOSMetadataException 으로 거절한다")
    void create_whenDuplicatedActive_throws() {
        // given
        OSMetadataCreateRequest request = new OSMetadataCreateRequest(
                OSName.ROCKY_LINUX_9, "9.6", null
        );
        OSMetadata activeRow = OSMetadata.builder()
                .id(7L).osName(OSName.ROCKY_LINUX_9).osVersion("9.6")
                .isEnabled(true).isDeprecated(false).isDeleted(false).build();
        given(osMetadataRepository.findAllByOsNameAndOsVersion(OSName.ROCKY_LINUX_9, "9.6"))
                .willReturn(List.of(activeRow));

        // when / then
        assertThatThrownBy(() -> osMetadataService.create(request))
                .isInstanceOf(DuplicateOSMetadataException.class);
        verify(osMetadataRepository, never()).save(any());
    }

    @Test
    @DisplayName("update(happy) : description 만 변경된다 — osVersion 은 도메인 불변 정책으로 채널 자체 부재 (R1-2)")
    void update_whenDescriptionChanges_appliesEntityUpdate() {
        // given
        OSMetadata image = OSMetadata.builder()
                .id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.6")
                .description("옛 설명").isEnabled(true).isDeleted(false).build();
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L))
                .willReturn(Optional.of(image));
        OSMetadataUpdateRequest request = new OSMetadataUpdateRequest("새 설명");

        // when
        osMetadataService.update(1L, request);

        // then
        assertThat(image.getDescription()).isEqualTo("새 설명");
        assertThat(image.getOsVersion()).isEqualTo("9.6");   // osVersion 은 불변
        // R1-2 — Service.update() 는 충돌 검사 자체가 없으므로 exists/findAll 호출 0
        verify(osMetadataRepository, never()).save(any());
    }

    @Test
    @DisplayName("create(fail) : ACTIVE + SOFT_DELETED 혼재면 가장 살아 있는 ACTIVE 기준으로 Duplicate 409 (HF30-1 — 종전 창 대신)")
    void create_whenActiveAndSoftDeletedCoexist_throwsDuplicateForActive() {
        OSMetadataCreateRequest request = new OSMetadataCreateRequest(OSName.ROCKY_LINUX_9, "9.6", null);
        OSMetadata activeRow = OSMetadata.builder()
                .id(7L).osName(OSName.ROCKY_LINUX_9).osVersion("9.6")
                .isEnabled(true).isDeprecated(false).isDeleted(false).build();
        OSMetadata softDeletedRow = OSMetadata.builder()
                .id(8L).osName(OSName.ROCKY_LINUX_9).osVersion("9.6")
                .isEnabled(false).isDeprecated(false).isDeleted(true).build();
        given(osMetadataRepository.findAllByOsNameAndOsVersion(OSName.ROCKY_LINUX_9, "9.6"))
                .willReturn(List.of(softDeletedRow, activeRow));

        assertThatThrownBy(() -> osMetadataService.create(request))
                .isInstanceOf(DuplicateOSMetadataException.class)
                .hasMessageStartingWith("이미 등록된 OS 버전입니다.");
        verify(osMetadataRepository, never()).save(any());
    }

    @Test
    @DisplayName("addISO(happy) : 업로드 스트림을 저장하며 계산한 SHA-256 checksum 을 그대로 엔티티에 기록한다")
    void addISO_storesChecksumOfUploadedBytes(@TempDir Path tempDir) throws Exception {
        // given
        byte[] content = "dummy-iso-content-bytes".getBytes();
        String expectedHash = sha256Hex(content);
        Path target = tempDir.resolve("rocky95.iso");
        MockMultipartFile file = new MockMultipartFile(
                "file", "rocky95.iso", "application/octet-stream", content);
        ISOCreateRequest req = new ISOCreateRequest(target.toString(), "dvd.iso", "신규", false);

        OSMetadata parent = OSMetadata.builder()
                .id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.5")
                .isEnabled(true).isDeleted(false).build();
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L))
                .willReturn(Optional.of(parent));
        given(isoRepository.findFirstByOsMetadata_IdAndIsoPathAndIsDeletedFalse(1L, target.toString()))
                .willReturn(Optional.empty());
        given(isoRepository.findAllByOsMetadata_IdAndManifestHashAndIsDeletedFalse(any(), eq(expectedHash)))
                .willReturn(List.of());
        stubMarkerService();

        ArgumentCaptor<ISO> captor = ArgumentCaptor.forClass(ISO.class);
        given(isoRepository.save(captor.capture()))
                .willAnswer(inv -> ISO.builder()
                        .id(42L)
                        .osMetadata(parent)
                        .isoPath(((ISO) inv.getArgument(0)).getIsoPath())
                        .checksum(((ISO) inv.getArgument(0)).getChecksum())
                        .description(((ISO) inv.getArgument(0)).getDescription())
                        .isEnabled(true).isDeleted(false)
                        .build());

        // when
        Long id = isoRegistrationService.add(1L, req, file);

        // then
        assertThat(id).isEqualTo(42L);
        assertThat(captor.getValue().getChecksum()).isEqualTo(expectedHash);
        assertThat(Files.exists(target)).isTrue();
        assertThat(Files.readAllBytes(target)).isEqualTo(content);
    }

    @Test
    @DisplayName("addISO(duplicate) : 동일 내용의 활성 ISO 가 있으면 방금 저장한 파일을 삭제하고 DuplicateISOContentException 을 던진다")
    void addISO_whenDuplicateContent_rollbacksFile(@TempDir Path tempDir) throws Exception {
        byte[] content = "same-bytes".getBytes();
        String hash = sha256Hex(content);
        Path target = tempDir.resolve("duplicate.iso");
        MockMultipartFile file = new MockMultipartFile(
                "file", "duplicate.iso", "application/octet-stream", content);
        ISOCreateRequest req = new ISOCreateRequest(target.toString(), "dvd.iso", "중복 시도", false);

        OSMetadata parent = OSMetadata.builder()
                .id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.5")
                .isEnabled(true).isDeleted(false).build();
        ISO existing = ISO.builder()
                .id(99L)
                .osMetadata(parent)
                .isoPath("/data/iso/original.iso")
                .checksum(hash)
                .isEnabled(true).isDeleted(false)
                .build();
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L))
                .willReturn(Optional.of(parent));
        given(isoRepository.findFirstByOsMetadata_IdAndIsoPathAndIsDeletedFalse(1L, target.toString()))
                .willReturn(Optional.empty());
        given(isoRepository.findAllByOsMetadata_IdAndManifestHashAndIsDeletedFalse(any(), eq(hash)))
                .willReturn(List.of(existing));
        // duplicate 케이스는 sidecar 충돌 사전 검사까지만 markerService 가 호출됨 — resolve 만 stub
        given(markerService.resolveMarkerFile(any(), any(MarkerLayout.class)))
                .willAnswer(inv -> {
                    Path p = inv.getArgument(0);
                    return p.resolveSibling(p.getFileName() + ".provision.json");
                });

        // when / then
        assertThatThrownBy(() -> isoRegistrationService.add(1L, req, file))
                .isInstanceOf(DuplicateISOContentException.class)
                .hasMessageContaining("/data/iso/original.iso");

        // 방금 저장했던 중복 파일은 디스크에서 제거되어야 한다 — 공간 낭비 방지가 핵심 목적
        assertThat(Files.exists(target)).isFalse();
        verify(isoRepository, never()).save(any());
    }

    @Test
    @DisplayName("findById : ISO 의 저장된 마지막 무결성 상태를 응답에 반영한다")
    void findById_usesStoredIntegrityStatus() {
        ISO iso = ISO.builder()
                .id(5L)
                .isoPath("/mnt/iso/dvd.iso")
                .checksum("hash")
                .manifestHash("hash")
                .markerSignature("sig")
                .description("")
                .isEnabled(true)
                .isDeleted(false)
                .build();
        iso.recordIntegritySnapshot(IntegrityStatus.SIGNATURE_INVALID, java.time.Instant.now());

        OSMetadata image = OSMetadata.builder()
                .id(1L)
                .osName(OSName.ROCKY_LINUX_9)
                .osVersion("9.5")
                .description("")
                .isEnabled(true)
                .isDeleted(false)
                .build();
        image.getIsos().add(iso);

        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(image));
        given(envRepository.findAllByOsMetadata_IdOrderByEnvironmentCode_ValueAsc(1L)).willReturn(List.of());
        given(grpRepository.findAllByOsMetadata_IdOrderByGroupCode_ValueAsc(1L)).willReturn(List.of());

        var response = osMetadataService.findById(1L);

        assertThat(response.isos()).hasSize(1);
        assertThat(response.isos().get(0).integrityStatus()).isEqualTo(IntegrityStatus.SIGNATURE_INVALID);
    }

    // R1-4-3 — verifyAndRecordIntegrity 시나리오는 IsoIntegrityServiceTest 로 이동.

    /* ─────────────────────────── S3.3 (K13) — hardener / markerService 회귀 차단 ─────────────────────────── */

    @Test
    @DisplayName("S3.3 (K13) addIso : sidecar 작성 직후 FileSystemHardener.applyDefaultPermissionsForFile 가 호출된다")
    void addIso_hardenerInvokedAfterSidecarWrite(@TempDir Path tempDir) throws Exception {
        byte[] content = "iso-bytes".getBytes();
        String hash = sha256Hex(content);
        Path target = tempDir.resolve("rocky.iso");
        MockMultipartFile file = new MockMultipartFile(
                "file", "rocky.iso", "application/octet-stream", content);
        ISOCreateRequest req = new ISOCreateRequest(target.toString(), "dvd.iso", "신규", false);

        OSMetadata parent = OSMetadata.builder()
                .id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.5")
                .isEnabled(true).isDeleted(false).build();
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L))
                .willReturn(Optional.of(parent));
        given(isoRepository.findFirstByOsMetadata_IdAndIsoPathAndIsDeletedFalse(1L, target.toString()))
                .willReturn(Optional.empty());
        given(isoRepository.findAllByOsMetadata_IdAndManifestHashAndIsDeletedFalse(any(), eq(hash)))
                .willReturn(List.of());
        stubMarkerService();
        given(isoRepository.save(any(ISO.class)))
                .willAnswer(inv -> ISO.builder()
                        .id(7L).osMetadata(parent)
                        .isoPath(((ISO) inv.getArgument(0)).getIsoPath())
                        .checksum(hash).manifestHash(hash).markerSignature(null)
                        .isEnabled(true).isDeleted(false).build());

        isoRegistrationService.add(1L, req, file);

        // ISO 본체 파일 권한 적용 (line 245) + sidecar 파일 권한 적용 (line 314) — 두 번 호출되어야 한다.
        Path expectedSidecar = target.resolveSibling(target.getFileName() + ".provision.json");
        verify(fileSystemHardener).applyDefaultPermissionsForFile(target);
        verify(fileSystemHardener).applyDefaultPermissionsForFile(expectedSidecar);
    }

    @Test
    @DisplayName("S3.3 (K13) addIso : sidecar 경로는 markerService.resolveMarkerFile(SIDECAR) 으로 계산 (DRY 회귀 차단)")
    void addIso_sidecarPathResolvedViaMarkerService(@TempDir Path tempDir) throws Exception {
        byte[] content = "iso-bytes-2".getBytes();
        String hash = sha256Hex(content);
        Path target = tempDir.resolve("centos.iso");
        MockMultipartFile file = new MockMultipartFile(
                "file", "centos.iso", "application/octet-stream", content);
        ISOCreateRequest req = new ISOCreateRequest(target.toString(), "dvd.iso", "신규", false);

        OSMetadata parent = OSMetadata.builder()
                .id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.5")
                .isEnabled(true).isDeleted(false).build();
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L))
                .willReturn(Optional.of(parent));
        given(isoRepository.findFirstByOsMetadata_IdAndIsoPathAndIsDeletedFalse(1L, target.toString()))
                .willReturn(Optional.empty());
        given(isoRepository.findAllByOsMetadata_IdAndManifestHashAndIsDeletedFalse(any(), eq(hash)))
                .willReturn(List.of());
        stubMarkerService();
        given(isoRepository.save(any(ISO.class)))
                .willAnswer(inv -> ISO.builder()
                        .id(8L).osMetadata(parent)
                        .isoPath(((ISO) inv.getArgument(0)).getIsoPath())
                        .checksum(hash).manifestHash(hash)
                        .isEnabled(true).isDeleted(false).build());

        isoRegistrationService.add(1L, req, file);

        // sidecar 사전 충돌 검사 (prepareIsoRegistration) + finalize 단계의 hardener 인자 계산 — 총 2회 호출.
        // SIDECAR layout 명명 규칙이 미래에 바뀌어도 hardener 호출이 silent drift 되지 않도록 markerService 위임을 강제한다.
        verify(markerService, org.mockito.Mockito.atLeast(2))
                .resolveMarkerFile(eq(target), eq(MarkerLayout.SIDECAR));
    }

    @Test
    @org.junit.jupiter.api.Disabled("R1-4-1 — restoreISO 가 IsoLifecycleService 로 이동, 본 시나리오는 IsoLifecycleServiceTest 영역")
    @DisplayName("S3.3 (K13) restoreISO : 디스크 자원을 건드리지 않으므로 hardener 호출이 없다 (회귀 가드)")
    void restoreIso_hardenerNotInvokedSinceNoFileWrite() {
        // restoreISO 는 isDeleted 플래그만 false 로 전환한다. 파일 시스템에 새로 쓰는 자원이 없으므로
        // hardener 호출은 부적절하며, 누가 실수로 파일 쓰기를 추가했을 때 본 테스트가 깨져 알람 역할을 한다.
        OSMetadata parent = OSMetadata.builder()
                .id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.5")
                .isEnabled(true).isDeleted(false).build();
        ISO deletedIso = ISO.builder()
                .id(2L).osMetadata(parent).isoPath("/mnt/iso/x.iso")
                .checksum("h").manifestHash("h").markerSignature("s")
                .isEnabled(true).isDeleted(true).build();
        // S5-2-3-1 — restoreISO 가 부모 가드 위해 findById 로 lookup (deleted 포함 → 부모 deleted 면 거절).
        given(osMetadataRepository.findById(1L)).willReturn(Optional.of(parent));
        given(isoRepository.findByIdAndOsMetadata_Id(2L, 1L)).willReturn(Optional.of(deletedIso));

        // R1-4-1 — restoreISO 는 IsoLifecycleService 로 이동. 본 시나리오는 RhelPostCreationTaskStrategyTest 또는 IsoLifecycleServiceTest 에서 다룸

        verify(fileSystemHardener, never()).applyDefaultPermissionsForFile(any());
        assertThat(deletedIso.isDeleted()).isFalse();
    }

    @Test
    @DisplayName("S3.3 (K13) updateISO : 메타데이터만 수정하므로 hardener 호출이 없다 (회귀 가드)")
    void updateIso_hardenerNotInvokedSinceMetadataOnly() {
        // updateISO 는 isoPath 문자열 / description 만 갱신한다. 파일 교체가 없으므로 hardener 호출이 없어야 하며,
        // 향후 파일 교체 흐름이 추가되면 본 테스트가 실패하여 hardener 호출 누락을 강제로 노출시킨다.
        OSMetadata parent = OSMetadata.builder()
                .id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.5")
                .isEnabled(true).isDeleted(false).build();
        ISO iso = ISO.builder()
                .id(3L).osMetadata(parent).isoPath("/mnt/iso/old.iso")
                .checksum("h").manifestHash("h").markerSignature("s")
                .isEnabled(true).isDeleted(false).build();
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(parent));
        given(isoRepository.findByIdAndOsMetadata_Id(3L, 1L)).willReturn(Optional.of(iso));

        osMetadataService.updateISO(1L, 3L,
                new com.example.serverprovision.management.os.dto.request.ISOUpdateRequest(
                        "/mnt/iso/old.iso", "새 이름", "수정된 설명"));

        verify(fileSystemHardener, never()).applyDefaultPermissionsForFile(any());
        assertThat(iso.getDescription()).isEqualTo("수정된 설명");
        // MA9 — 이름은 DB 표지라 바꿔도 경로는 그대로다.
        assertThat(iso.getName()).isEqualTo("새 이름");
        assertThat(iso.getIsoPath()).isEqualTo("/mnt/iso/old.iso");
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(bytes));
    }

    // ==== S5-12 — ISO 등록 background job placeholder 합성 회귀 ====

    /**
     * BackgroundJob mock 헬퍼. type / status / metadata.osId / subtitle 만 설정.
     */
    private com.example.serverprovision.global.job.BackgroundJob mockJob(
            com.example.serverprovision.global.job.enums.JobType type,
            com.example.serverprovision.global.job.enums.JobStatus status,
            String osId,
            String isoPath
    ) {
        com.example.serverprovision.global.job.BackgroundJob job =
                org.mockito.Mockito.mock(com.example.serverprovision.global.job.BackgroundJob.class);
        org.mockito.Mockito.lenient().when(job.getType()).thenReturn(type);
        org.mockito.Mockito.lenient().when(job.getStatus()).thenReturn(status);
        org.mockito.Mockito.lenient().when(job.getMetadata()).thenReturn(java.util.Map.of("osId", osId));
        org.mockito.Mockito.lenient().when(job.getSubtitle()).thenReturn(isoPath);
        return job;
    }

    private OSMetadata buildEmptyImage(Long id) {
        return OSMetadata.builder().id(id).osName(OSName.ROCKY_LINUX_9).osVersion("9.5")
                .isEnabled(true).isDeleted(false).build();
    }

    @Test
    @DisplayName("S5-12 — active job 0 + DB only : placeholder 0, base 그대로")
    void s5_12_noActiveJobs() {
        OSMetadata image = buildEmptyImage(1L);
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(image));
        given(backgroundJobService.snapshot()).willReturn(List.of());

        var response = osMetadataService.findById(1L);

        assertThat(response.isos()).isEmpty();
    }

    @Test
    @DisplayName("S5-12 — active ISO_REGISTRATION (osId 매칭) → placeholder 1")
    void s5_12_activeJobMatchingOsId() {
        OSMetadata image = buildEmptyImage(7L);
        given(osMetadataRepository.findByIdAndIsDeletedFalse(7L)).willReturn(Optional.of(image));
        // Mockito : given() 안에서 mockJob() 의 내부 stubbing 충돌 회피 — 객체 먼저 생성 후 use.
        var job = mockJob(com.example.serverprovision.global.job.enums.JobType.ISO_REGISTRATION,
                com.example.serverprovision.global.job.enums.JobStatus.RUNNING,
                "7", "/opt/iso/rocky/9/minimal.iso");
        given(backgroundJobService.snapshot()).willReturn(List.of(job));

        var response = osMetadataService.findById(7L);

        assertThat(response.isos()).hasSize(1);
        assertThat(response.isos().get(0).inProgress()).isTrue();
        assertThat(response.isos().get(0).isoPath()).isEqualTo("/opt/iso/rocky/9/minimal.iso");
        assertThat(response.isos().get(0).id()).isNull();
    }

    @Test
    @DisplayName("S5-12 — active job 의 osId 불일치 : placeholder 0 (다른 OS 의 job 은 흡수 안 함)")
    void s5_12_activeJobDifferentOsId() {
        OSMetadata image = buildEmptyImage(7L);
        given(osMetadataRepository.findByIdAndIsDeletedFalse(7L)).willReturn(Optional.of(image));
        var job = mockJob(com.example.serverprovision.global.job.enums.JobType.ISO_REGISTRATION,
                com.example.serverprovision.global.job.enums.JobStatus.RUNNING,
                "999",  // ← 다른 OS
                "/opt/iso/other/x.iso");
        given(backgroundJobService.snapshot()).willReturn(List.of(job));

        var response = osMetadataService.findById(7L);

        assertThat(response.isos()).isEmpty();
    }

    @Test
    @DisplayName("S5-12 — DB + active job (isoPath 동일, race) : 중복 회피로 placeholder 0")
    void s5_12_duplicatePathAvoided() {
        OSMetadata parent = buildEmptyImage(1L);
        ISO iso = ISO.builder().id(5L).osMetadata(parent).isoPath("/opt/iso/rocky/9/dvd.iso")
                .checksum("h").manifestHash("h").markerSignature("s")
                .isEnabled(true).isDeleted(false).build();
        parent.getIsos().add(iso);
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(parent));
        var job = mockJob(com.example.serverprovision.global.job.enums.JobType.ISO_REGISTRATION,
                com.example.serverprovision.global.job.enums.JobStatus.RUNNING,
                "1", "/opt/iso/rocky/9/dvd.iso");
        given(backgroundJobService.snapshot()).willReturn(List.of(job));

        var response = osMetadataService.findById(1L);

        assertThat(response.isos()).hasSize(1);
        assertThat(response.isos().get(0).inProgress()).isFalse();
        assertThat(response.isos().get(0).id()).isEqualTo(5L);
    }

    @Test
    @DisplayName("S5-12 — COMPLETED job : placeholder 0 (isActive() false)")
    void s5_12_completedJobNoPlaceholder() {
        OSMetadata image = buildEmptyImage(1L);
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(image));
        var job = mockJob(com.example.serverprovision.global.job.enums.JobType.ISO_REGISTRATION,
                com.example.serverprovision.global.job.enums.JobStatus.COMPLETED,
                "1", "/opt/iso/x.iso");
        given(backgroundJobService.snapshot()).willReturn(List.of(job));

        assertThat(osMetadataService.findById(1L).isos()).isEmpty();
    }

    @Test
    @DisplayName("S5-12 — FAILED job : placeholder 0 (isActive() false)")
    void s5_12_failedJobNoPlaceholder() {
        OSMetadata image = buildEmptyImage(1L);
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(image));
        var job = mockJob(com.example.serverprovision.global.job.enums.JobType.ISO_REGISTRATION,
                com.example.serverprovision.global.job.enums.JobStatus.FAILED,
                "1", "/opt/iso/x.iso");
        given(backgroundJobService.snapshot()).willReturn(List.of(job));

        assertThat(osMetadataService.findById(1L).isos()).isEmpty();
    }

    @Test
    @DisplayName("S5-12 — ISOResponse.inProgress factory : id=null, inProgress=true, 다른 필드 default")
    void s5_12_isoResponseInProgressFactory() {
        var placeholder = com.example.serverprovision.management.os.dto.response.ISOResponse
                .inProgress("/opt/iso/foo.iso");

        assertThat(placeholder.id()).isNull();
        assertThat(placeholder.isoPath()).isEqualTo("/opt/iso/foo.iso");
        assertThat(placeholder.inProgress()).isTrue();
        assertThat(placeholder.isEnabled()).isFalse();
        assertThat(placeholder.isDeleted()).isFalse();
        assertThat(placeholder.isDeprecated()).isFalse();
        assertThat(placeholder.extracted()).isFalse();
        assertThat(placeholder.providedEnvironmentCodes()).isEmpty();
        assertThat(placeholder.providedPackageGroupCount()).isZero();
    }

    // ==== S8-3 — 조회 조건 =============================================

    @Test
    @DisplayName("findAllGrouped(S8-3) : 조건은 OS 버전에 걸고 맞는 버전이 없는 OS 이름은 묶음이 없다 · OS 이름 표시명도 검색 대상")
    void findAllGrouped_filtersVersionsBeforeGrouping() {
        OSMetadata rocky = OSMetadata.builder()
                .id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.6").isEnabled(true).isDeleted(false).build();
        OSMetadata ubuntu = OSMetadata.builder()
                .id(2L).osName(OSName.UBUNTU).osVersion("24.04").isEnabled(false).isDeleted(false).build();
        given(osMetadataRepository.findAllByIsDeletedFalseOrderByOsNameAscCreatedAtDesc()).willReturn(List.of(rocky, ubuntu));

        var byName = osMetadataService.findAllGrouped(
                new ResourceListQuery(OSName.ROCKY_LINUX_9.getDisplayName().toUpperCase(), null, null, false));
        assertThat(byName).extracting(g -> g.osName()).containsExactly(OSName.ROCKY_LINUX_9);

        var disabledOnly = osMetadataService.findAllGrouped(new ResourceListQuery(null, false, null, false));
        assertThat(disabledOnly).extracting(g -> g.osName()).containsExactly(OSName.UBUNTU);
    }

    private OSMetadata osWithLiveAndDeletedIso() {
        OSMetadata parent = OSMetadata.builder()
                .id(1L).osName(OSName.ROCKY_LINUX_9).osVersion("9.7")
                .isEnabled(true).isDeleted(false).build();
        parent.getIsos().add(ISO.builder().id(2L).osMetadata(parent).isoPath("/mnt/iso/live.iso")
                .checksum("h").manifestHash("h").markerSignature("s").isEnabled(true).isDeleted(false).build());
        parent.getIsos().add(ISO.builder().id(3L).osMetadata(parent).isoPath("/mnt/iso/gone.iso")
                .checksum("h").manifestHash("h").markerSignature("s").isEnabled(true).isDeleted(true).build());
        return parent;
    }

    @Test
    @DisplayName("HF47 findById(happy) : 삭제 포함이면 ISO 구획이 목록 화면처럼 삭제된 ISO 도 그린다")
    void findById_whenIncludeDeletedIsos_keepsDeletedIso() {
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(osWithLiveAndDeletedIso()));

        assertThat(osMetadataService.findById(1L, true).isos())
                .extracting(r -> r.isoPath()).containsExactly("/mnt/iso/live.iso", "/mnt/iso/gone.iso");
    }

    @Test
    @DisplayName("HF47 findById(happy) : 기본 조회는 삭제된 ISO 를 뺀다(종전 동작 유지)")
    void findById_default_excludesDeletedIso() {
        given(osMetadataRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(osWithLiveAndDeletedIso()));

        assertThat(osMetadataService.findById(1L).isos())
                .extracting(r -> r.isoPath()).containsExactly("/mnt/iso/live.iso");
    }
}
