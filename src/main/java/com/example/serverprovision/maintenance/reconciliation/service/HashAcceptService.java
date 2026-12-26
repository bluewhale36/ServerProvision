package com.example.serverprovision.maintenance.reconciliation.service;

import com.example.serverprovision.global.exception.UserFacingMessage;
import com.example.serverprovision.global.job.enums.JobType;
import com.example.serverprovision.global.job.service.BackgroundJobService;
import com.example.serverprovision.global.marker.ContentAcceptEffect;
import com.example.serverprovision.global.marker.ContentAcceptNotice;
import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.Markable;
import com.example.serverprovision.global.marker.MarkableScanner;
import com.example.serverprovision.global.marker.MarkerContent;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.marker.service.ProvisionMarkerService;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.global.trash.service.TypedNameGuard;
import com.example.serverprovision.maintenance.reconciliation.entity.Drift;
import com.example.serverprovision.maintenance.reconciliation.entity.DriftHandling;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftAction;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftHandlingAction;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftHandlingRepository;
import com.example.serverprovision.maintenance.reconciliation.dto.response.AcceptConfirmResponse;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftAccessDeniedException;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftNotFoundException;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftResolutionNotAllowedException;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * S6-3-4 — "내용 변경 수용" : 의도된 파일 교체를 사람이 선언하면 등록 지문을 현재 내용으로 갱신한다.
 * 변조 가능성을 정본으로 굳히는 가장 무거운 액션이라 다음의 안전장치를 겹친다:
 *
 * <ul>
 *   <li><b>자원명 입력 확인</b>({@link TypedNameGuard} — 영구삭제와 동급의 승인 의식) + [AUDIT] 감사 로그.</li>
 *   <li><b>감지 시점 지문({@code drift.observedHash})과 실행 시점 재계산 지문의 대조</b> — 그 사이
 *       파일이 또 바뀌었으면 실패 처리해, 사용자가 확인한 내용과 다른 것이 정본화되는 사고를 차단
 *       (Tripwire high-security 모드 등가 — 업계 조사 report 참조).</li>
 *   <li>대용량 지문 재계산(수 분)은 비동기 — 점검 잠금과 공유하지 않는다(최악은 옛 판정 1회 재보고,
 *       다음 점검에서 자연 소멸). 같은 카드의 중복 시작만 차단.</li>
 *   <li>최고 관리자만 한다({@link DriftAction#ACCEPT_CONTENT}). 서버에서 파일을 바꾼 사람이 스스로 정본으로 굳히지 못하게 한다.</li>
 *   <li>수용에 따라 도메인에서 함께 바뀌어야 하는 것은 {@link ContentAcceptEffect} 가 같은 트랜잭션에서 한다(BIOS 승인 취소).</li>
 * </ul>
 */
@Slf4j
@Service
public class HashAcceptService {

	private final Map<ResourceType, MarkableScanner> scanners;
	private final Map<ResourceType, ContentAcceptEffect> effects;
	private final ProvisionMarkerService markerService;
	private final BackgroundJobService backgroundJobService;
	private final DriftRepository driftRepository;
	private final DriftHandlingRepository driftHandlingRepository;
	private final PathReconciliationService reconciliationService;
	private final Clock clock;
	private final HashAcceptService self;
	// 자원 (종류, 번호) 단위 중복 차단 — driftId 단위면 같은 자원을 가리키는 구 보고서의 다른 카드로
	// 동시 수용이 뚫린다 (적대적 검증 발견).
	private final Set<ResourceKey> inFlight = ConcurrentHashMap.newKeySet();

	public HashAcceptService(
			List<MarkableScanner> scanners,
			List<ContentAcceptEffect> effects,
			ProvisionMarkerService markerService,
			BackgroundJobService backgroundJobService,
			DriftRepository driftRepository,
			DriftHandlingRepository driftHandlingRepository,
			PathReconciliationService reconciliationService,
			Clock clock,
			@Lazy HashAcceptService self
	) {
		this.scanners = scanners.stream()
				.collect(Collectors.toUnmodifiableMap(MarkableScanner::supportedType, s -> s));
		this.effects = effects.stream()
				.collect(Collectors.toUnmodifiableMap(ContentAcceptEffect::supportedType, e -> e));
		this.markerService = markerService;
		this.backgroundJobService = backgroundJobService;
		this.driftRepository = driftRepository;
		this.driftHandlingRepository = driftHandlingRepository;
		this.reconciliationService = reconciliationService;
		this.clock = clock;
		this.self = self;
	}

	/** 등급이 모자라면 그 사유. 서버의 403 판정이 부른다. 화면의 비활성 사유는 같은 표({@link DriftAction#blockReasons})에서 나온다. */
	public Optional<String> permissionBlock(Collection<Role> roles) {
		return DriftAction.ACCEPT_CONTENT.blockReason(roles);
	}

	/**
	 * 수용 확인 창이 보일 것. 입력해야 할 자원명과, 수용하면 함께 바뀌는 것의 안내다. 검사 순서는 권한 403, 드리프트 404, 상태 409 다.
	 */
	@Transactional(readOnly = true)
	public AcceptConfirmResponse confirmOf(Long driftId, Collection<Role> roles) {
		assertPermitted(roles);
		Drift drift = driftRepository.findById(driftId)
				.orElseThrow(() -> new DriftNotFoundException(driftId));
		if (drift.getKind() != DriftKind.HASH_MISMATCH) {
			throw DriftResolutionNotAllowedException.notApplicable(drift.getKind());
		}
		Markable resource = scannerFor(drift.getResourceType())
				.findActiveMarkableById(drift.getResourceId())
				.orElseThrow(DriftResolutionNotAllowedException::staleState);
		return AcceptConfirmResponse.of(resource.displayName(), noticeOf(drift));
	}

	/**
	 * 동기 검증부 — 통과 시 백그라운드 작업을 시작하고 jobId 를 반환. 등급이 모자라면 403, 그 밖의 거절은 409 + 이유.
	 *
	 * @param actor 수용을 요청한 계정. 배경 스레드에는 로그인 정보가 없어 여기서 받아 넘긴다
	 */
	public String triggerAccept(Long driftId, String typedName, Collection<Role> roles, String actor) {
		assertPermitted(roles);
		// 수용도 "시스템이 상태를 바꾸는 해결"이므로 전면 차단 마스터의 지배를 받는다 —
		// 관찰(동결) 모드에서 가장 파괴적인 정본화만 뚫리는 비일관 차단 (적대적 검증 발견, SSOT 공유).
		if (!reconciliationService.isResolutionEnabled()) {
			throw DriftResolutionNotAllowedException.globalOff();
		}
		Drift drift = driftRepository.findById(driftId)
				.orElseThrow(() -> new DriftNotFoundException(driftId));
		if (drift.getKind() != DriftKind.HASH_MISMATCH) {
			throw DriftResolutionNotAllowedException.notApplicable(drift.getKind());
		}
		assertOpen(drift);
		if (drift.getObservedHash() == null) {
			// 스냅샷 도입 전에 만들어진 카드 — 대조 기준이 없어 진행 불가. 재점검으로 새 카드 유도.
			throw DriftResolutionNotAllowedException.staleState();
		}
		Markable resource = scannerFor(drift.getResourceType())
				.findActiveMarkableById(drift.getResourceId())
				.orElseThrow(DriftResolutionNotAllowedException::staleState);
		TypedNameGuard.verify(resource, typedName);
		// 다른 작업이 쓰는 자원처럼 지금 수용하면 실패할 것은 작업을 시작하기 전에 사유와 함께 거절한다.
		effectOf(drift).flatMap(effect -> effect.blockOf(drift.getResourceId())).ifPresent(reason -> {
			throw DriftResolutionNotAllowedException.of(reason);
		});
		ResourceKey key = new ResourceKey(drift.getResourceType(), drift.getResourceId());
		if (!inFlight.add(key)) {
			throw DriftResolutionNotAllowedException.acceptInProgress();
		}
		String jobId;
		try {
			jobId = backgroundJobService.register(
					JobType.HASH_ACCEPT,
					"내용 수용: " + resource.displayName(),
					"지문 재계산 후 정본 갱신",
					BackgroundJobService.stagesOf(HashAcceptStage.values())
			);
		} catch (RuntimeException e) {
			inFlight.remove(key);
			throw e;
		}
		self.runAccept(jobId, driftId, key, actor);
		return jobId;
	}

	@Async
	public void runAccept(String jobId, Long driftId, ResourceKey key, String actor) {
		try {
			backgroundJobService.startStage(jobId, HashAcceptStage.ACCEPTING);
			String resourceName = self.performAccept(driftId, actor);
			backgroundJobService.complete(jobId, Map.of("acceptedResource", resourceName));
		} catch (RuntimeException e) {
			log.error("[hash-accept] 내용 수용 실패. driftId={}", driftId, e);
			backgroundJobService.fail(jobId, UserFacingMessage.jobFailure("내용 수용 실패: ", e));
		} finally {
			inFlight.remove(key);
		}
	}

	@Transactional
	public String performAccept(Long driftId, String actor) {
		Drift drift = driftRepository.findById(driftId)
				.orElseThrow(() -> new IllegalStateException("드리프트가 이미 정리되었습니다. 다시 점검한 뒤 확인해야 합니다."));
		assertOpen(drift);
		MarkableScanner scanner = scannerFor(drift.getResourceType());
		Markable resource = scanner.findActiveMarkableById(drift.getResourceId())
				.orElseThrow(() -> new IllegalStateException("자원이 더 이상 활성 상태가 아닙니다."));

		Optional<String> recomputed = scanner.recomputeManifestHash(resource);
		if (recomputed.isEmpty()) {
			throw new IllegalStateException("본체 파일에 접근할 수 없습니다. 파일 상태를 확인해야 합니다.");
		}
		if (!recomputed.get().equals(drift.getObservedHash())) {
			// 사용자가 카드에서 확인·대조한 그 내용과 다른 것이 정본화되는 사고 차단.
			throw new IllegalStateException("확인한 내용과 파일이 다시 달라졌습니다. 다시 점검한 뒤 새 보고에서 진행해야 합니다.");
		}

		MarkerContent existing = markerService.read(resource.getResourcePath(), resource.getMarkerLayout());
		MarkerContent updated = new MarkerContent(
				existing.resourceType(), existing.resourceId(), existing.attributes(),
				Instant.now(),                 // 정본 인정 시각 갱신
				recomputed.get(), null
		);
		String signature = markerService.computeSignature(updated);

		// 순서가 안전장치다 (적대적 검증 CRITICAL 반영) — DB 변이(카드 제거·엔티티 갱신)를 먼저 실행하고
		// 즉시 flush 해, 동시 dismiss/보고서 정리와의 충돌(낙관적 잠금)을 "파일 쓰기 전"에 표면화한다.
		// 종전 순서(파일 먼저)는 충돌 롤백 시 파일만 정본화되고 감사 로그가 소실되는 최악 조합이었다.
		// 파일 쓰기를 마지막에 두면 잔여 위험은 "커밋 자체 실패" 한 가지로 줄어든다. 그 경우 마커(신값)와
		// DB(구값)가 어긋나는데, 정밀 점검은 DB 의 등록 지문과도 같아야 내용 변경을 닫으므로
		// (PathReconciliationService.matchesRegistered) 표시가 열린 채 남아 다시 수용할 수 있다.
		resource.reissueMarker(recomputed.get(), signature);
		// MK4-1 — 카드 제거가 아니라 문제 종료. 순서(DB 변이 → flush → 파일 쓰기)는 그대로 유지한다.
		Instant handledAt = Instant.now();
		drift.resolve(handledAt, DriftHandlingAction.ACCEPT_HASH);
		driftHandlingRepository.save(DriftHandling.of(
				drift, DriftHandlingAction.ACCEPT_HASH, handledAt, resource.getResourcePath().toString(), null, null));
		// 도메인에서 함께 바뀌어야 하는 것(BIOS 승인 취소)도 파일 쓰기 전에 끝낸다. 여기서 막히면 파일은 건드리지 않고 되돌린다.
		effectOf(drift).ifPresent(effect -> effect.onAccepted(drift.getResourceId(), actor, LocalDateTime.now(clock)));
		driftRepository.flush();

		markerService.write(resource.getResourcePath(), resource.getMarkerLayout(), updated.withSignature(signature));
		log.warn("[AUDIT] 내용 변경 수용 — {}#{} ({}) 등록 지문 {}… → {}… (자원명 확인 경유, drift {}, actor {})",
				drift.getResourceType(), drift.getResourceId(), resource.displayName(),
				truncate(existing.manifestHash()), truncate(recomputed.get()), driftId, actor);
		return resource.displayName();
	}

	/** 이미 닫힌 드리프트는 수용하지 않는다. 사유의 출처는 화면의 [해결] 비활성과 같은 {@code Drift.resolveBlockReason()} 이다. */
	private static void assertOpen(Drift drift) {
		String blockReason = drift.resolveBlockReason();
		if (blockReason != null) {
			throw DriftResolutionNotAllowedException.of(blockReason);
		}
	}

	private void assertPermitted(Collection<Role> roles) {
		if (permissionBlock(roles).isPresent()) {
			throw new DriftAccessDeniedException(DriftAction.ACCEPT_CONTENT);
		}
	}

	private Optional<ContentAcceptEffect> effectOf(Drift drift) {
		return Optional.ofNullable(effects.get(drift.getResourceType()));
	}

	private Optional<ContentAcceptNotice> noticeOf(Drift drift) {
		return effectOf(drift).flatMap(effect -> effect.noticeOf(drift.getResourceId()));
	}

	private MarkableScanner scannerFor(ResourceType type) {
		MarkableScanner scanner = scanners.get(type);
		if (scanner == null) {
			throw new IllegalStateException("지원하지 않는 자원 종류 : " + type);
		}
		return scanner;
	}

	private static String truncate(String hash) {
		return hash == null ? "?" : hash.substring(0, Math.min(12, hash.length()));
	}
}
