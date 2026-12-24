package com.example.serverprovision.maintenance.reconciliation.service;

import com.example.serverprovision.global.job.service.BackgroundJobService;
import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.Markable;
import com.example.serverprovision.global.marker.MarkableScanner;
import com.example.serverprovision.global.marker.MarkerContent;
import com.example.serverprovision.global.marker.MarkerLayout;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.marker.service.ProvisionMarkerService;
import com.example.serverprovision.maintenance.reconciliation.entity.Drift;
import com.example.serverprovision.maintenance.reconciliation.entity.DriftReport;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftHandlingAction;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftStatus;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftHandlingRepository;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftReportRepository;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftRepository;
import com.example.serverprovision.maintenance.reconciliation.service.resolution.GhostDbRowClearResolution;
import com.example.serverprovision.maintenance.reconciliation.service.resolution.PathDriftResolution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import java.util.Map;

/**
 * 내용 변경 드리프트가 닫히는 조건(HF67). 정밀 점검이 그 자원의 지문을 실제로 견줘 표지와 DB 의 등록 지문 모두와 같았을 때만 닫는다.
 * 이 표시가 굽기 차단의 근거라서, 서명 불일치나 본체 없음처럼 내용을 견주지 못한 회차에 닫히면 바뀐 파일이 구워진다.
 */
class PathReconciliationContentChangeCloseTest {

	private static final String REGISTERED = "hash-abc";

	private ProvisionMarkerService markerService;
	private DriftReportRepository driftReportRepository;
	private DriftRepository driftRepository;
	private DriftHandlingRepository driftHandlingRepository;
	private MarkableScanner isoScanner;
	private com.example.serverprovision.maintenance.reconciliation.service.ReconciliationSettingsService settingsService;
	private PathReconciliationService service;

	@BeforeEach
	void setUp() {
		markerService = new ProvisionMarkerService();
		ReflectionTestUtils.setField(markerService, "secret", "test-secret");

		BackgroundJobService backgroundJobService = mock(BackgroundJobService.class);
		given(backgroundJobService.register(any(), anyString(), anyString(),
				org.mockito.ArgumentMatchers.<List<String>>any())).willReturn("job-1");

		driftReportRepository = mock(DriftReportRepository.class);
		given(driftReportRepository.save(any(DriftReport.class))).willAnswer(inv -> inv.getArgument(0));
		given(driftReportRepository.count()).willReturn(0L);

		driftRepository = mock(DriftRepository.class);
		given(driftRepository.save(any(Drift.class))).willAnswer(inv -> inv.getArgument(0));
		driftHandlingRepository = mock(DriftHandlingRepository.class);

		isoScanner = mock(MarkableScanner.class);
		given(isoScanner.supportedType()).willReturn(ResourceType.OS_ISO);

		// MK4-3-1 — 점검 설정은 이제 데이터베이스에서 온다. 저장소를 비워 두면 서비스가 이관 원본
		// (설정 파일 값)으로 답하므로, 종전 @Value 필드를 세팅하던 자리를 그대로 옮겨 쓸 수 있다.
		var settingRepository = mock(com.example.serverprovision.maintenance.reconciliation.repository.ReconciliationSettingRepository.class);
		given(settingRepository.findById(any())).willReturn(java.util.Optional.empty());
		given(settingRepository.findAll()).willReturn(List.of());
		settingsService = new com.example.serverprovision.maintenance.reconciliation.service.ReconciliationSettingsService(settingRepository);
		service = new PathReconciliationService(
				List.of(isoScanner), markerService, backgroundJobService,
				driftReportRepository, driftRepository, driftHandlingRepository,
				org.mockito.Mockito.mock(com.example.serverprovision.maintenance.reconciliation.repository.DriftObservationRepository.class),
				settingsService,
				org.mockito.Mockito.mock(com.example.serverprovision.provisioning.usage.ResourceUsageQuery.class),
				List.of(new PathDriftResolution(), new GhostDbRowClearResolution()), null);
		ReflectionTestUtils.setField(settingsService, "legacyStartupEnabled", true);
		ReflectionTestUtils.setField(settingsService, "legacyRetentionCount", 100);
		ReflectionTestUtils.setField(settingsService, "legacyAutoApplyKindsCsv", "");
		ReflectionTestUtils.setField(settingsService, "legacyExtraRootsCsv", "");
	}

	/** 점검 대상 자원. DB 의 등록 지문을 시나리오마다 정한다. 휴지통의 자원은 {@link #trashed} 로 만든다. */
	private static class Iso extends com.example.serverprovision.global.entity.LifecycleEntity implements Markable {
		private final Long id;
		private final Path path;
		private final String dbHash;
		Iso(Long id, Path path, String dbHash) {
			this.id = id;
			this.path = path;
			this.dbHash = dbHash;
		}
		static Iso trashed(Long id, Path path, String trashedPath) {
			Iso iso = new Iso(id, path, REGISTERED);
			iso.softDelete();
			iso.markTrashed(trashedPath);
			return iso;
		}
		@Override protected Long resourceId() { return id; }
		@Override protected com.example.serverprovision.global.entity.LifecycleEntity parentLifecycle() { return null; }
		@Override public Long getResourceId() { return id; }
		@Override public ResourceType getResourceType() { return ResourceType.OS_ISO; }
		@Override public Path getResourcePath() { return path; }
		@Override public MarkerLayout getMarkerLayout() { return MarkerLayout.SIDECAR; }
		@Override public String getManifestHash() { return dbHash; }
		@Override public String getMarkerSignature() { return "sig"; }
		@Override public void reissueMarker(String h, String sg) { }
	}

	private Path body(Path tmp) throws Exception {
		Path iso = tmp.resolve("iso/dvd.iso");
		Files.createDirectories(iso.getParent());
		Files.writeString(iso, "body");
		return iso;
	}

	private void writeMarker(Path resourcePath, String markerHash, boolean validSignature) {
		MarkerContent unsigned = new MarkerContent(
				ResourceType.OS_ISO.name(), 42L, Map.of(), Instant.now(), markerHash, null);
		String signature = validSignature ? markerService.computeSignature(unsigned) : "broken-signature";
		markerService.write(resourcePath, MarkerLayout.SIDECAR, unsigned.withSignature(signature));
	}

	/** 앞 회차의 정밀 점검이 연 내용 변경 표시. */
	private Drift openContentChange() {
		Instant seen = Instant.parse("2026-12-23T00:00:00Z");
		Drift drift = Drift.builder()
				.resourceType(ResourceType.OS_ISO).resourceId(42L).kind(DriftKind.HASH_MISMATCH)
				.oldPath("/old/path").newPath(null)
				.firstDetectedAt(seen.minusSeconds(3600)).lastObservedAt(seen)
				.observedHash("hash-changed")
				.build();
		ReflectionTestUtils.setField(drift, "id", 5L);
		given(driftRepository.findByStatusNot(DriftStatus.RESOLVED)).willReturn(List.of(drift));
		return drift;
	}

	private void scan(boolean deep) {
		ReflectionTestUtils.invokeMethod(service, "performScan", deep, "job-1");
	}

	@Test
	@DisplayName("지문을 견줘 표지와 DB 의 등록 지문 모두와 같으면 닫는다. 운영자가 파일을 되돌려 놓은 경우다")
	void closes_whenContentMatchesMarkerAndRegisteredHash(@TempDir Path tmp) throws Exception {
		Path iso = body(tmp);
		writeMarker(iso, REGISTERED, true);
		Iso resource = new Iso(42L, iso, REGISTERED);
		given(isoScanner.findActiveMarkables()).willReturn(List.of(resource));
		given(isoScanner.recomputeManifestHash(resource)).willReturn(Optional.of(REGISTERED));
		Drift contentChange = openContentChange();

		scan(true);

		assertThat(contentChange.getStatus()).isEqualTo(DriftStatus.RESOLVED);
		assertThat(contentChange.getResolvedBy()).isEqualTo(DriftHandlingAction.SCAN_UNOBSERVED);
	}

	@Test
	@DisplayName("DB 에 등록 지문이 없는 옛 자원은 표지와 같으면 닫는다")
	void closes_whenRegisteredHashIsAbsent(@TempDir Path tmp) throws Exception {
		Path iso = body(tmp);
		writeMarker(iso, REGISTERED, true);
		Iso resource = new Iso(42L, iso, null);
		given(isoScanner.findActiveMarkables()).willReturn(List.of(resource));
		given(isoScanner.recomputeManifestHash(resource)).willReturn(Optional.of(REGISTERED));
		Drift contentChange = openContentChange();

		scan(true);

		assertThat(contentChange.getStatus()).isEqualTo(DriftStatus.RESOLVED);
	}

	@Test
	@DisplayName("표지와는 같지만 DB 의 등록 지문과 다르면 닫지 않는다. 수용 도중 표지만 쓰이고 DB 가 되돌려진 경우다")
	void staysOpen_whenMarkerMatchesButRegisteredHashDiffers(@TempDir Path tmp) throws Exception {
		Path iso = body(tmp);
		writeMarker(iso, "hash-changed", true);
		Iso resource = new Iso(42L, iso, REGISTERED);
		given(isoScanner.findActiveMarkables()).willReturn(List.of(resource));
		given(isoScanner.recomputeManifestHash(resource)).willReturn(Optional.of("hash-changed"));
		Drift contentChange = openContentChange();

		scan(true);

		assertThat(contentChange.getStatus()).isNotEqualTo(DriftStatus.RESOLVED);
	}

	@Test
	@DisplayName("표지의 서명이 깨져 내용을 견주지 못한 회차에는 닫지 않는다. 서명 불일치가 함께 열릴 뿐이다")
	void staysOpen_whenSignatureInvalid(@TempDir Path tmp) throws Exception {
		Path iso = body(tmp);
		writeMarker(iso, REGISTERED, false);
		Iso resource = new Iso(42L, iso, REGISTERED);
		given(isoScanner.findActiveMarkables()).willReturn(List.of(resource));
		Drift contentChange = openContentChange();

		scan(true);

		assertThat(contentChange.getStatus()).isNotEqualTo(DriftStatus.RESOLVED);
		assertThat(contentChange.getResolvedBy()).isNull();
	}

	@Test
	@DisplayName("지문을 다시 계산하지 못한 회차에는 닫지 않는다. 입출력 오류 한 번으로 표시가 사라지지 않는다")
	void staysOpen_whenRecomputeFails(@TempDir Path tmp) throws Exception {
		Path iso = body(tmp);
		writeMarker(iso, REGISTERED, true);
		Iso resource = new Iso(42L, iso, REGISTERED);
		given(isoScanner.findActiveMarkables()).willReturn(List.of(resource));
		given(isoScanner.recomputeManifestHash(resource)).willReturn(Optional.empty());
		Drift contentChange = openContentChange();

		scan(true);

		assertThat(contentChange.getStatus()).isNotEqualTo(DriftStatus.RESOLVED);
	}

	@Test
	@DisplayName("본체가 자리에 없어 내용을 견주지 못한 회차에는 닫지 않는다. 폴더를 잠시 옮겼다 되돌려도 표시가 남는다")
	void staysOpen_whenBodyMissing(@TempDir Path tmp) throws Exception {
		Path iso = tmp.resolve("iso/dvd.iso");
		Files.createDirectories(iso.getParent());
		writeMarker(iso, REGISTERED, true);
		Iso resource = new Iso(42L, iso, REGISTERED);
		given(isoScanner.findActiveMarkables()).willReturn(List.of(resource));
		Drift contentChange = openContentChange();

		scan(true);

		assertThat(contentChange.getStatus()).isNotEqualTo(DriftStatus.RESOLVED);
	}

	@Test
	@DisplayName("휴지통으로 옮긴 자원의 표시는 닫지 않는다. 복구하면 표시가 그대로 있다")
	void staysOpen_whileTrashed(@TempDir Path tmp) throws Exception {
		Path iso = tmp.resolve("iso/dvd.iso");
		Path trashed = tmp.resolve("trash/dvd_x.iso");
		Files.createDirectories(trashed.getParent());
		Files.writeString(trashed, "body");
		given(isoScanner.findActiveMarkables()).willReturn(List.of());
		given(isoScanner.findTrashed()).willReturn(List.of(Iso.trashed(42L, iso, trashed.toString())));
		Drift contentChange = openContentChange();

		scan(true);

		assertThat(contentChange.getStatus()).isNotEqualTo(DriftStatus.RESOLVED);
	}

	@Test
	@DisplayName("영구 삭제되어 활성에도 휴지통에도 없는 자원의 표시는 닫는다. 견줄 대상이 없다")
	void closes_whenResourceIsPurged() {
		given(isoScanner.findActiveMarkables()).willReturn(List.of());
		given(isoScanner.findTrashed()).willReturn(List.of());
		Drift contentChange = openContentChange();

		scan(true);

		assertThat(contentChange.getStatus()).isEqualTo(DriftStatus.RESOLVED);
		assertThat(contentChange.getResolvedBy()).isEqualTo(DriftHandlingAction.SCAN_UNOBSERVED);
	}

	@Test
	@DisplayName("일반 점검은 내용을 견주지 않으므로 닫지 않는다")
	void staysOpen_onQuickScan(@TempDir Path tmp) throws Exception {
		Path iso = body(tmp);
		writeMarker(iso, REGISTERED, true);
		given(isoScanner.findActiveMarkables()).willReturn(List.of(new Iso(42L, iso, REGISTERED)));
		Drift contentChange = openContentChange();

		scan(false);

		assertThat(contentChange.getStatus()).isNotEqualTo(DriftStatus.RESOLVED);
	}

	@Test
	@DisplayName("닫아도 되는지는 종류가 답한다. 정밀 점검만 보는 종류는 내용을 견줘 같았을 때만이고, 그 밖의 종류는 보이지 않으면 닫는다")
	void kindAnswersWhetherUnobservedCloses() {
		assertThat(DriftKind.HASH_MISMATCH.closesUnobserved(true, true)).isTrue();
		assertThat(DriftKind.HASH_MISMATCH.closesUnobserved(true, false)).isFalse();
		assertThat(DriftKind.HASH_MISMATCH.closesUnobserved(false, true)).isFalse();
		assertThat(DriftKind.MISSING.closesUnobserved(false, false)).isTrue();
		assertThat(DriftKind.SIGNATURE_INVALID.closesUnobserved(true, false)).isTrue();
	}
}
