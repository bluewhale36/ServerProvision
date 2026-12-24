package com.example.serverprovision.maintenance.reconciliation.service;

import com.example.serverprovision.global.exception.TypedNameMismatchException;
import com.example.serverprovision.global.job.service.BackgroundJobService;
import com.example.serverprovision.global.marker.ContentAcceptEffect;
import com.example.serverprovision.global.marker.ContentAcceptNotice;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftHandlingAction;
import com.example.serverprovision.maintenance.reconciliation.dto.response.AcceptConfirmResponse;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftAccessDeniedException;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftNotFoundException;
import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.Markable;
import com.example.serverprovision.global.marker.MarkableScanner;
import com.example.serverprovision.global.marker.MarkerContent;
import com.example.serverprovision.global.marker.MarkerLayout;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.marker.service.ProvisionMarkerService;
import com.example.serverprovision.maintenance.reconciliation.entity.Drift;
import com.example.serverprovision.maintenance.reconciliation.entity.DriftObservation;
import com.example.serverprovision.maintenance.reconciliation.entity.DriftReport;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftStatus;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftResolutionNotAllowedException;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftHandlingRepository;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftRepository;
import com.example.serverprovision.maintenance.reconciliation.vo.ScanPopulation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * S6-3-4 — 내용 변경 수용의 단위 검증.
 * 승인 의식(자원명)·스냅샷 대조(재변경 차단)·정본 갱신·감사까지의 계약을 고정한다.
 */
class HashAcceptServiceTest {

    private static final Set<Role> SUPER = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);
    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T05:00:00Z"), ZoneId.of("Asia/Seoul"));

    private MarkableScanner scanner;
    private ContentAcceptEffect effect;
    private BackgroundJobService backgroundJobService;
    private DriftRepository driftRepository;
    private DriftHandlingRepository driftHandlingRepository;
    private ProvisionMarkerService markerService;
    private PathReconciliationService reconciliationService;
    private HashAcceptService service;

    @BeforeEach
    void setUp() {
        scanner = mock(MarkableScanner.class);
        given(scanner.supportedType()).willReturn(ResourceType.OS_ISO);
        backgroundJobService = mock(BackgroundJobService.class);
        given(backgroundJobService.register(any(), anyString(), anyString(),
                org.mockito.ArgumentMatchers.<List<String>>any())).willReturn("job-1");
        driftRepository = mock(DriftRepository.class);
        driftHandlingRepository = mock(DriftHandlingRepository.class);
        markerService = new ProvisionMarkerService();
        ReflectionTestUtils.setField(markerService, "secret", "test-secret");
        reconciliationService = mock(PathReconciliationService.class);
        given(reconciliationService.isResolutionEnabled()).willReturn(true);
        effect = mock(ContentAcceptEffect.class);
        given(effect.supportedType()).willReturn(ResourceType.OS_ISO);
        given(effect.noticeOf(42L)).willReturn(Optional.empty());
        service = serviceWith(List.of(effect));
    }

    private HashAcceptService serviceWith(List<ContentAcceptEffect> effects) {
        HashAcceptService built = new HashAcceptService(
                List.of(scanner), effects, markerService, backgroundJobService, driftRepository,
                driftHandlingRepository, reconciliationService, CLOCK, null);
        ReflectionTestUtils.setField(built, "self", built);
        return built;
    }

    private Drift hashDriftInReport(Long id, String observedHash) {
        DriftReport report = DriftReport.builder()
                .scannedAt(Instant.now()).scanDurationMs(10).deep(true).population(ScanPopulation.of(1, 0, 0)).build();
        Drift drift = Drift.builder()
                .resourceType(ResourceType.OS_ISO).resourceId(42L).kind(DriftKind.HASH_MISMATCH)
                .oldPath("/iso/dvd.iso").newPath(null).firstDetectedAt(Instant.now()).lastObservedAt(Instant.now())
                .observedHash(observedHash)
                .build();
        report.addObservation(observationOf(drift));
        ReflectionTestUtils.setField(drift, "id", id);
        given(driftRepository.findById(id)).willReturn(Optional.of(drift));
        return drift;
    }

    /**
     * MK4-1 — 문제 하나를 한 회차에 얹는 픽스처. 스캔이 {@code linkObservations} 에서 만드는 것과 같은 모양.
     */
    private static DriftObservation observationOf(Drift drift) {
        return DriftObservation.builder()
                .drift(drift).observedAt(drift.getFirstDetectedAt())
                .oldPath(drift.getOldPath()).newPath(drift.getNewPath())
                .detail(drift.getDetail()).observedHash(drift.getObservedHash())
                .build();
    }

    private Markable activeIso(Path path, String displayName) {
        Markable m = mock(Markable.class);
        given(m.getResourceId()).willReturn(42L);
        given(m.getResourceType()).willReturn(ResourceType.OS_ISO);
        given(m.getResourcePath()).willReturn(path);
        given(m.getMarkerLayout()).willReturn(MarkerLayout.SIDECAR);
        given(m.displayName()).willReturn(displayName);
        return m;
    }

    private void writeMarker(Path resourcePath, String hash) {
        MarkerContent unsigned = new MarkerContent(
                ResourceType.OS_ISO.name(), 42L, Map.of("k", "v"), Instant.now(), hash, null);
        markerService.write(resourcePath, MarkerLayout.SIDECAR,
                unsigned.withSignature(markerService.computeSignature(unsigned)));
    }

    @Test
    @DisplayName("수용 성공 : 자원명 확인 → 재계산=스냅샷 일치 → 마커 지문·서명 갱신 + 문제 해결 + 완료")
    void acceptsCurrentContent(@TempDir Path tmp) throws Exception {
        Path iso = tmp.resolve("dvd.iso");
        Files.writeString(iso, "new-content");
        writeMarker(iso, "hash-old"); // 등록 지문은 옛 값
        Drift drift = hashDriftInReport(1L, "hash-new");
        Markable resource = activeIso(iso, "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));
        given(scanner.recomputeManifestHash(resource)).willReturn(Optional.of("hash-new"));

        String jobId = service.triggerAccept(1L, "Rocky Linux 9.6 dvd.iso", SUPER, "root");

        assertThat(jobId).isEqualTo("job-1");
        MarkerContent after = markerService.read(iso, MarkerLayout.SIDECAR);
        assertThat(after.manifestHash()).isEqualTo("hash-new");                     // 정본 갱신
        assertThat(markerService.verifySignature(after)).isTrue();                  // 재서명 유효
        assertThat(after.attributes()).containsEntry("k", "v");                     // 부속 정보 보존
        assertThat(drift.getStatus()).isEqualTo(DriftStatus.RESOLVED);              // MK4-1 — 문제가 닫힌다
        verify(resource).reissueMarker("hash-new", after.signature());              // DB 반영
        verify(backgroundJobService).complete("job-1",
                Map.of("acceptedResource", "Rocky Linux 9.6 dvd.iso"));
    }

    @Test
    @DisplayName("거절 : 자원명 불일치 → 작업 시작 없이 예외 (승인 의식)")
    void rejectsWrongTypedName(@TempDir Path tmp) {
        hashDriftInReport(2L, "hash-new");
        Markable resource = activeIso(tmp.resolve("dvd.iso"), "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));

        assertThatThrownBy(() -> service.triggerAccept(2L, "엉뚱한 이름", SUPER, "root"))
                .isInstanceOf(TypedNameMismatchException.class);
        verify(backgroundJobService, never()).register(any(), anyString(), anyString(),
                org.mockito.ArgumentMatchers.<List<String>>any());
    }

    @Test
    @DisplayName("실패 처리 : 실행 시점 재계산이 감지 스냅샷과 다름 → 정본 갱신 없이 작업 실패 (재변경 차단)")
    void failsWhenContentChangedAgain(@TempDir Path tmp) throws Exception {
        Path iso = tmp.resolve("dvd.iso");
        Files.writeString(iso, "changed-again");
        writeMarker(iso, "hash-old");
        Drift drift = hashDriftInReport(3L, "hash-new"); // 사용자가 확인한 스냅샷
        Markable resource = activeIso(iso, "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));
        given(scanner.recomputeManifestHash(resource)).willReturn(Optional.of("hash-third")); // 또 바뀜

        service.triggerAccept(3L, "Rocky Linux 9.6 dvd.iso", SUPER, "root");

        verify(backgroundJobService).fail(org.mockito.ArgumentMatchers.eq("job-1"), anyString());
        verify(backgroundJobService, never()).complete(anyString(),
                org.mockito.ArgumentMatchers.<Map<String, String>>any());
        assertThat(markerService.read(iso, MarkerLayout.SIDECAR).manifestHash()).isEqualTo("hash-old"); // 정본 불변
        assertThat(drift.getStatus()).isEqualTo(DriftStatus.OPEN);                                        // 문제 유지
    }

    @Test
    @DisplayName("거절 : 스냅샷 없는 구형 카드 / 잘못된 종류 → 409 (재점검 유도·안전망)")
    void rejectsStaleOrWrongKind(@TempDir Path tmp) {
        // 스냅샷 없음
        hashDriftInReport(4L, null);
        assertThatThrownBy(() -> service.triggerAccept(4L, "x", SUPER, "root"))
                .isInstanceOf(DriftResolutionNotAllowedException.class);

        // 다른 종류 (direct POST 안전망)
        DriftReport report = DriftReport.builder()
                .scannedAt(Instant.now()).scanDurationMs(10).deep(false).population(ScanPopulation.of(1, 0, 0)).build();
        Drift missing = Drift.builder()
                .resourceType(ResourceType.OS_ISO).resourceId(42L).kind(DriftKind.MISSING)
                .oldPath("/x").firstDetectedAt(Instant.now()).lastObservedAt(Instant.now()).build();
        report.addObservation(observationOf(missing));
        ReflectionTestUtils.setField(missing, "id", 5L);
        given(driftRepository.findById(5L)).willReturn(Optional.of(missing));
        assertThatThrownBy(() -> service.triggerAccept(5L, "x", SUPER, "root"))
                .isInstanceOf(DriftResolutionNotAllowedException.class);
    }

    @Test
    @DisplayName("거절 : 전면 차단 마스터(resolution-enabled) OFF → 수용도 동결 (관찰 모드 일관성)")
    void rejectsWhenMasterOff(@TempDir Path tmp) {
        given(reconciliationService.isResolutionEnabled()).willReturn(false);
        assertThatThrownBy(() -> service.triggerAccept(9L, "x", SUPER, "root"))
                .isInstanceOf(DriftResolutionNotAllowedException.class)
                // MK4-3-1 — 사용자 노출 문구에서 설정 키 이름을 걷어냈다.
                .hasMessageContaining("시스템 해결이 꺼져 있어");
    }

    @Test
    @DisplayName("거절 : 같은 자원의 수용이 진행 중이면 다른 카드로도 시작 불가 (자원 단위 중복 차단)")
    void rejectsWhenSameResourceInFlight(@TempDir Path tmp) throws Exception {
        Path iso = tmp.resolve("dvd.iso");
        Files.writeString(iso, "new-content");
        hashDriftInReport(10L, "hash-new");
        Markable resource = activeIso(iso, "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));
        @SuppressWarnings("unchecked")
        java.util.Set<com.example.serverprovision.global.trash.ResourceKey> inFlight =
                (java.util.Set<com.example.serverprovision.global.trash.ResourceKey>)
                        ReflectionTestUtils.getField(service, "inFlight");
        inFlight.add(new com.example.serverprovision.global.trash.ResourceKey(ResourceType.OS_ISO, 42L));

        assertThatThrownBy(() -> service.triggerAccept(10L, "Rocky Linux 9.6 dvd.iso", SUPER, "root"))
                .isInstanceOf(DriftResolutionNotAllowedException.class)
                .hasMessageContaining("진행 중");
        verify(backgroundJobService, never()).register(any(), anyString(), anyString(),
                org.mockito.ArgumentMatchers.<List<String>>any());
    }

    @Test
    @DisplayName("경합 안전 순서 : DB 변이 flush(충돌 표면화)가 파일 쓰기보다 먼저 — 충돌 시 마커 불변 + 감사 소실 없음")
    void dbConflictSurfacesBeforeFileWrite(@TempDir Path tmp) throws Exception {
        Path iso = tmp.resolve("dvd.iso");
        Files.writeString(iso, "new-content");
        writeMarker(iso, "hash-old");
        hashDriftInReport(11L, "hash-new");
        Markable resource = activeIso(iso, "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));
        given(scanner.recomputeManifestHash(resource)).willReturn(Optional.of("hash-new"));
        // 동시 dismiss/보고서 정리와의 낙관적 잠금 충돌을 flush 시점 예외로 재현
        org.mockito.Mockito.doThrow(new org.springframework.orm.ObjectOptimisticLockingFailureException("Drift", 11L))
                .when(driftRepository).flush();

        service.triggerAccept(11L, "Rocky Linux 9.6 dvd.iso", SUPER, "root");

        verify(backgroundJobService).fail(org.mockito.ArgumentMatchers.eq("job-1"), anyString());
        // 파일은 정본화되지 않음 — 종전 순서라면 이미 새 지문으로 덮여 감사 없는 정본화가 됐을 지점
        assertThat(markerService.read(iso, MarkerLayout.SIDECAR).manifestHash()).isEqualTo("hash-old");
    }

    // ==== HF67 — 등급 제한, 수용에 따르는 도메인 효과, 확인 창 ====================

    @Test
    @DisplayName("거절 : 최고 관리자가 아니면 403. 다른 판정보다 먼저라 드리프트도 읽지 않는다")
    void rejectsBelowSuperAdmin() {
        given(reconciliationService.isResolutionEnabled()).willReturn(false);   // 시스템 해결이 꺼져 있어도 권한이 먼저다

        assertThatThrownBy(() -> service.triggerAccept(1L, "x", ADMIN, "admin"))
                .isInstanceOf(DriftAccessDeniedException.class)
                .hasMessage("내용 변경 수용은 최고 관리자만 할 수 있습니다.");
        assertThatThrownBy(() -> service.triggerAccept(1L, "x", Set.of(), null))
                .isInstanceOf(DriftAccessDeniedException.class);
        verifyNoInteractions(driftRepository);
        assertThat(service.permissionBlock(ADMIN)).contains("내용 변경 수용은 최고 관리자만 할 수 있습니다.");
        assertThat(service.permissionBlock(SUPER)).isEmpty();
    }

    @Test
    @DisplayName("수용 성공 : 그 자원 종류의 효과가 요청한 계정과 시각으로 불린다")
    void runsDomainEffectWithActor(@TempDir Path tmp) throws Exception {
        Path iso = tmp.resolve("dvd.iso");
        Files.writeString(iso, "new-content");
        writeMarker(iso, "hash-old");
        hashDriftInReport(20L, "hash-new");
        Markable resource = activeIso(iso, "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));
        given(scanner.recomputeManifestHash(resource)).willReturn(Optional.of("hash-new"));

        service.triggerAccept(20L, "Rocky Linux 9.6 dvd.iso", SUPER, "root");

        verify(effect).onAccepted(42L, "root", LocalDateTime.of(2026, 12, 24, 14, 0));
    }

    @Test
    @DisplayName("효과가 거절하면 수용 전체가 실패한다 : 표지 파일은 옛 지문 그대로다")
    void effectFailureLeavesMarkerUntouched(@TempDir Path tmp) throws Exception {
        Path iso = tmp.resolve("dvd.iso");
        Files.writeString(iso, "new-content");
        writeMarker(iso, "hash-old");
        hashDriftInReport(21L, "hash-new");
        Markable resource = activeIso(iso, "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));
        given(scanner.recomputeManifestHash(resource)).willReturn(Optional.of("hash-new"));
        org.mockito.Mockito.doThrow(new IllegalStateException("다른 작업이 쓰고 있습니다."))
                .when(effect).onAccepted(any(), anyString(), any());

        service.triggerAccept(21L, "Rocky Linux 9.6 dvd.iso", SUPER, "root");

        verify(backgroundJobService).fail(org.mockito.ArgumentMatchers.eq("job-1"), anyString());
        assertThat(markerService.read(iso, MarkerLayout.SIDECAR).manifestHash()).isEqualTo("hash-old");
    }

    @Test
    @DisplayName("거절 : 이미 해결된 드리프트는 수용하지 않는다. 낡은 화면에서 온 요청도, 대기하던 작업도 같다")
    void rejectsAlreadyResolvedDrift(@TempDir Path tmp) throws Exception {
        Path iso = tmp.resolve("dvd.iso");
        Files.writeString(iso, "new-content");
        writeMarker(iso, "hash-old");
        Drift drift = hashDriftInReport(22L, "hash-new");
        drift.resolve(Instant.now(), DriftHandlingAction.SCAN_UNOBSERVED);
        Markable resource = activeIso(iso, "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));

        assertThatThrownBy(() -> service.triggerAccept(22L, "Rocky Linux 9.6 dvd.iso", SUPER, "root"))
                .isInstanceOf(DriftResolutionNotAllowedException.class)
                .hasMessageContaining("이미 해결된 드리프트입니다.");
        assertThatThrownBy(() -> service.performAccept(22L, "root"))
                .isInstanceOf(DriftResolutionNotAllowedException.class);

        verify(backgroundJobService, never()).register(any(), anyString(), anyString(), any());
        verify(effect, never()).onAccepted(any(), anyString(), any());
        assertThat(markerService.read(iso, MarkerLayout.SIDECAR).manifestHash()).isEqualTo("hash-old");
    }

    @Test
    @DisplayName("거절 : 지금은 수용할 수 없는 자원이면 작업을 시작하기 전에 그 사유로 409 다")
    void rejectsBeforeJobWhenEffectBlocks(@TempDir Path tmp) throws Exception {
        Path iso = tmp.resolve("dvd.iso");
        Files.writeString(iso, "new-content");
        writeMarker(iso, "hash-old");
        hashDriftInReport(23L, "hash-new");
        Markable resource = activeIso(iso, "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));
        given(effect.blockOf(42L)).willReturn(Optional.of("BIOS 자료 수집이 이 펌웨어를 쓰고 있습니다."));

        assertThatThrownBy(() -> service.triggerAccept(23L, "Rocky Linux 9.6 dvd.iso", SUPER, "root"))
                .isInstanceOf(DriftResolutionNotAllowedException.class)
                .hasMessageContaining("BIOS 자료 수집이 이 펌웨어를 쓰고 있습니다.");

        verify(backgroundJobService, never()).register(any(), anyString(), anyString(), any());
        assertThat(markerService.read(iso, MarkerLayout.SIDECAR).manifestHash()).isEqualTo("hash-old");
    }

    @Test
    @DisplayName("효과가 없는 자원 종류 : 지문만 갱신하고 끝난다")
    void acceptsWithoutEffect(@TempDir Path tmp) throws Exception {
        service = serviceWith(List.of());
        Path iso = tmp.resolve("dvd.iso");
        Files.writeString(iso, "new-content");
        writeMarker(iso, "hash-old");
        Drift drift = hashDriftInReport(22L, "hash-new");
        Markable resource = activeIso(iso, "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));
        given(scanner.recomputeManifestHash(resource)).willReturn(Optional.of("hash-new"));

        service.triggerAccept(22L, "Rocky Linux 9.6 dvd.iso", SUPER, "root");

        assertThat(markerService.read(iso, MarkerLayout.SIDECAR).manifestHash()).isEqualTo("hash-new");
        assertThat(drift.getStatus()).isEqualTo(DriftStatus.RESOLVED);
        assertThat(service.confirmOf(22L, SUPER)).isEqualTo(new AcceptConfirmResponse("Rocky Linux 9.6 dvd.iso", null, List.of()));
    }

    @Test
    @DisplayName("확인 창 : 입력할 자원명과, 수용하면 함께 바뀌는 것과 그 영향을 낸다")
    void confirmCarriesNameAndNotice(@TempDir Path tmp) {
        hashDriftInReport(23L, "hash-new");
        Markable resource = activeIso(tmp.resolve("dvd.iso"), "Rocky Linux 9.6 dvd.iso");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.of(resource));
        given(effect.noticeOf(42L)).willReturn(Optional.of(
                new ContentAcceptNotice("수용하면 승인이 취소됩니다.", List.of("진행 중인 서버가 있습니다."))));

        assertThat(service.confirmOf(23L, SUPER))
                .isEqualTo(new AcceptConfirmResponse("Rocky Linux 9.6 dvd.iso", "수용하면 승인이 취소됩니다.",
                        List.of("진행 중인 서버가 있습니다.")));
    }

    @Test
    @DisplayName("확인 창의 거절 : 등급 403, 드리프트 없음 404, 종류가 다르거나 자원이 사라짐 409")
    void confirmRejections() {
        assertThatThrownBy(() -> service.confirmOf(23L, ADMIN)).isInstanceOf(DriftAccessDeniedException.class);

        given(driftRepository.findById(404L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.confirmOf(404L, SUPER)).isInstanceOf(DriftNotFoundException.class);

        hashDriftInReport(24L, "hash-new");
        given(scanner.findActiveMarkableById(42L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.confirmOf(24L, SUPER)).isInstanceOf(DriftResolutionNotAllowedException.class);

        Drift missing = Drift.builder()
                .resourceType(ResourceType.OS_ISO).resourceId(42L).kind(DriftKind.MISSING)
                .oldPath("/x").firstDetectedAt(Instant.now()).lastObservedAt(Instant.now()).build();
        given(driftRepository.findById(25L)).willReturn(Optional.of(missing));
        assertThatThrownBy(() -> service.confirmOf(25L, SUPER)).isInstanceOf(DriftResolutionNotAllowedException.class);
    }
}
