package com.example.serverprovision.maintenance.trash.controller;

import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.Markable;
import com.example.serverprovision.global.marker.MarkableScanner;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.global.trash.RestoreBlockReason;
import com.example.serverprovision.global.trash.TrashActionGuards;
import com.example.serverprovision.global.trash.TrashPolicy;
import com.example.serverprovision.global.trash.TrashRestoreEvaluator;
import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.maintenance.reconciliation.service.PathReconciliationService;
import com.example.serverprovision.maintenance.trash.dto.response.TrashItemResponse;
import com.example.serverprovision.maintenance.trash.service.TrashTtlExtensionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * MK3 — `/maintenance/trash` 페이지 + 보존기간 연장 endpoint.
 *
 * <p>4 도메인 (ISO / BIOS / BMC / Subprogram) 의 trash 자원을 합본해 페이지 모델에 노출.
 * 도메인 분기는 {@link MarkableScanner} SPI 다형성으로 응집 — 본 컨트롤러는 도메인 모르고 합산만.</p>
 */
@Slf4j
@Controller
@RequestMapping("/maintenance/trash")
@RequiredArgsConstructor
public class TrashController {

	private final TrashTtlExtensionService trashTtlExtensionService;
	private final List<MarkableScanner> scanners;
	private final TrashPolicy trashPolicy;
	private final UserPurgeService userPurgeService;   // HF31 — 사용자 영구 삭제 단일 진입점
	private final TrashActionGuards trashActionGuards;
	/**
	 * MK4-5-1 — 링크 대상 조회 전용. 복원 차단 판정에는 쓰지 않는다(그쪽은 파일시스템이 근거다).
	 */
	private final PathReconciliationService pathReconciliationService;

	private Map<ResourceType, MarkableScanner> scannersByType() {
		return scanners.stream().collect(Collectors.toMap(MarkableScanner::supportedType, s -> s));
	}

	/**
	 * TTL 7일 이내면 UI 강조.
	 */
	private static final Duration TTL_WARNING_THRESHOLD = Duration.ofDays(7);

	/**
	 * 휴지통 페이지 렌더.
	 */
	@GetMapping
	public String list(Model model) {
		Duration ttl = trashPolicy.getTtl();
		Instant now = Instant.now();
		// MK4-5-1 — 막힌 행에서 점검으로 가는 링크. 행마다 묻지 않고 한 번에 지도를 받는다.
		Map<ResourceKey, Long> trashLostDriftIds =
				pathReconciliationService.openDriftIdsOf(DriftKind.TRASH_LOST);

		List<TrashItemResponse> items = new ArrayList<>();
		for (MarkableScanner scanner : scanners) {
			// 정상 trash 자원
			for (Markable m : scanner.findTrashed()) {
				TrashItemResponse item = toResponse(m, ttl, now, false, trashLostDriftIds);
				if (item != null) items.add(item);
			}
			// MK3-1 — ghost row 합본. 4 영역 일관성을 위해 휴지통에 노출 + "정리" 액션만 활성.
			for (Markable m : scanner.findGhostMarkables()) {
				TrashItemResponse item = toResponse(m, ttl, now, true, trashLostDriftIds);
				if (item != null) items.add(item);
			}
		}
		// ghost (trashedAt=null) 가 nullsLast 로 뒤에 오게 정렬.
		items.sort(Comparator.comparing(TrashItemResponse::trashedAt, Comparator.nullsLast(Comparator.reverseOrder())));

		model.addAttribute("trashItems", items);
		// 등급이 모자라 막힌 행의 사유는 행마다 되풀이하지 않고 표 위에서 한 번만 말한다. 자원 종류마다 문장이 다르면 문장마다 한 번이다.
		model.addAttribute("permissionNotices", items.stream()
				.map(TrashItemResponse::permissionBlock).filter(Objects::nonNull).distinct().toList());
		return "maintenance/trash/list";
	}

	/**
	 * 자원별 보존기간 연장 (DCN-NEW4 a).
	 */
	@PostMapping("/{resourceType}/{resourceId}/extend")
	public String extendTtl(
			@PathVariable("resourceType") ResourceType resourceType,
			@PathVariable("resourceId") Long resourceId
	) {
		trashActionGuards.assertAllowed(resourceType, CurrentActor.roles());
		trashTtlExtensionService.extend(resourceType, resourceId);
		return "redirect:/maintenance/trash";
	}

	/**
	 * MK3 — 휴지통 페이지에서 직접 복원. 도메인-agnostic — scanner SPI 다형성으로 도메인별 service 위임.
	 * 4 단계 검증 + 마커 재발급은 도메인 service 책임 (trashLifecycleService 위임).
	 */
	@PostMapping("/{resourceType}/{resourceId}/restore")
	public String restore(
			@PathVariable("resourceType") ResourceType resourceType,
			@PathVariable("resourceId") Long resourceId,
			@org.springframework.web.bind.annotation.RequestParam(name = "cascade", required = false) Boolean cascade
	) {
		trashActionGuards.assertAllowed(resourceType, CurrentActor.roles());
		MarkableScanner scanner = scannersByType().get(resourceType);
		if (scanner == null) {
			throw new IllegalArgumentException("지원하지 않는 자원 종류 : " + resourceType);
		}
		// 메타 자원 (OS_IMAGE / BOARD_MODEL / RAID_CARD) 은 cascade 옵션 수신. 파일 자원은 cascade 무관 — 단순 위임.
		if (resourceType.isMetadata()) {
			scanner.restoreFromTrash(resourceId, Boolean.TRUE.equals(cascade));
		} else {
			scanner.restoreFromTrash(resourceId);
		}
		log.info("[trash] restore type={} id={} cascade={}", resourceType, resourceId, cascade);
		return "redirect:/maintenance/trash";
	}

	/**
	 * S5-2 — 휴지통 페이지에서 typed-name 검증 적용 영구삭제. SPI default 가 검증 책임 보유 —
	 * 본 controller 는 도메인 모르고 단순 위임.
	 */
	@PostMapping("/{resourceType}/{resourceId}/purge")
	public String purge(
			@PathVariable("resourceType") ResourceType resourceType,
			@PathVariable("resourceId") Long resourceId,
			@org.springframework.web.bind.annotation.RequestParam("typedName") String typedName
	) {
		trashActionGuards.assertAllowed(resourceType, CurrentActor.roles());
		// HF31 — 자원 화면과 같은 단일 진입점(자원명 확인 → PurgeExecutor: 감사 기록 · 휴지통 실물 정리). 실패 원인은 그대로 전파.
		userPurgeService.purge(resourceType, resourceId, typedName);
		return "redirect:/maintenance/trash";
	}

	/**
	 * Markable + lifecycle 메타를 TrashItemResponse 로 변환.
	 * <ul>
	 *   <li>{@code ghost=false} : 정상 trash 자원 — trashed_at / trashed_path 모두 있어야 함.
	 *       값 없는 (자원 부재) 케이스는 ghost 패스에서 별도 합본되므로 여기선 응답 제외 (null).</li>
	 *   <li>{@code ghost=true} : MK3-1 ghost row — trashed_at / trashed_path null 이 정상.
	 *       UI 의 "복구 불가" 배지 + 정리 버튼만 활성화 트리거.</li>
	 * </ul>
	 */
	private TrashItemResponse toResponse(Markable m, Duration ttl, Instant now, boolean ghost,
			Map<ResourceKey, Long> trashLostDriftIds) {
		if (!(m instanceof com.example.serverprovision.global.entity.LifecycleEntity lifecycle)) {
			return null;
		}
		Instant trashedAt = lifecycle.getTrashedAt();
		String trashedPath = lifecycle.getTrashedPath();
		// S5-2-3 — 메타 자원 (OS_IMAGE / BOARD_MODEL / RAID_CARD) 은 trashed_path=null 이 정상.
		boolean isMeta = m.getResourceType().isMetadata();
		if (!ghost && trashedAt == null) {
			return null;
		}
		if (!ghost && !isMeta && trashedPath == null) {
			// 파일 자원인데 trashed_path 가 null → ghost 영역. 본 메서드는 정상 trash 만 처리.
			return null;
		}
		MarkableScanner scanner = scannersByType().get(m.getResourceType());
		// HF4-1 — 만료 계산을 entity SSOT(trashExpiresAt)로 통일. 연장 가산분(ttl_extension_days) 반영.
		Instant expiresAt = lifecycle.trashExpiresAt(ttl);
		boolean ttlWarning = !ghost && expiresAt != null
				&& Duration.between(now, expiresAt).compareTo(TTL_WARNING_THRESHOLD) <= 0;
		java.nio.file.Path resourcePath = m.getResourcePath();
		String resourcePathStr = resourcePath != null ? resourcePath.toString() : "-";
		// S5-2+ — 메타 자원의 cascade preview. ghost 가 아닌 정상 trash 만 의미.
		String childPreview = null;
		if (!ghost && isMeta && scanner != null) {
			List<String> labels = scanner.findDeletedChildLabels(m.getResourceId());
			if (!labels.isEmpty()) {
				childPreview = String.join(", ", labels);
			}
		}
		// HF4-1 — 연장 버튼 활성 판정. 서버 가드(TrashTtlExtensionService)와 동일한 SPI 판정 하나를 공유.
		boolean ttlExtendable = !ghost && scanner != null && scanner.supportsTrashTtlExtension();
		// S5-2 — entity.displayName() 가 사용자 표시명 + typed-name 검증식. 5 list page 와 동일 합성식.
		String displayName = m.displayName();
		// ghost 자원은 typed-name 입력 불가 (raw row 정리 액션만 활성). null 로 두어 form 마커 분기에 활용.
		String typedName = ghost ? null : displayName;
		// S5-2-3-1 — 부모 자원 lookup. Markable 다형성으로 도메인 분기 없이 응집.
		ResourceType parentType = null;
		Long parentId = null;
		String parentDisplayName = null;
		boolean parentDeleted = false;
		java.util.Optional<Markable> parentOpt = m.getParentMarkable();
		if (parentOpt.isPresent()) {
			Markable parent = parentOpt.get();
			parentType = parent.getResourceType();
			parentId = parent.getResourceId();
			parentDisplayName = parent.displayName();
			if (parent instanceof com.example.serverprovision.global.entity.LifecycleEntity parentLc) {
				parentDeleted = parentLc.isDeleted();
			}
		}
		// MK4-5-1 — 복원 차단 판정. 서버 가드가 부르는 것과 같은 판정 하나를 공유하므로 화면과
		// 가드가 갈라지지 않는다. 사유가 라벨과 안내 문구를 함께 들고 있어 템플릿에 문구가 없다.
		RestoreBlockReason restoreBlock = TrashRestoreEvaluator.evaluate(m);
		// 막힌 이유를 다른 화면에서 풀어야 하는 사유일 때만 링크 대상을 찾는다. 없으면 null 이고,
		// 그 경우 화면은 다음 점검을 가리킨다 — 링크가 없다고 차단이 풀리지는 않는다.
		Long driftId = restoreBlock != null && restoreBlock.hasNextScreen()
				? trashLostDriftIds.get(new ResourceKey(m.getResourceType(), m.getResourceId()))
				: null;
		return new TrashItemResponse(
				m.getResourceType(),
				m.getResourceId(),
				displayName,
				resourcePathStr,
				trashedPath,
				trashedAt,
				expiresAt,
				ttlWarning,
				ghost,
				childPreview,
				typedName,
				parentType,
				parentId,
				parentDisplayName,
				parentDeleted,
				ttlExtendable,
				trashPolicy.getTtlDays(),
				restoreBlock,
				driftId,
				// HF26 — 영구삭제 사전 차단. 서버 가드(scanner.purgeFromTrash → 도메인 purge)와 같은 판정을 SPI 로 공유
				!ghost && scanner != null ? scanner.purgeBlockReason(m.getResourceId()) : null,
				trashActionGuards.blockReason(m.getResourceType(), CurrentActor.roles()).orElse(null)
		);
	}

	/**
	 * MK3-1 — Ghost row 정리 (DB row hard-delete). 휴지통 페이지의 ghost 행 "정리" 버튼 진입점.
	 * 도메인-agnostic — scanner SPI 의 {@code applyGhostClear} 위임. ghost 가 아닌 row 호출 시 scanner 가 거절.
	 */
	@PostMapping("/{resourceType}/{resourceId}/clear-ghost")
	public String clearGhost(
			@PathVariable("resourceType") ResourceType resourceType,
			@PathVariable("resourceId") Long resourceId
	) {
		trashActionGuards.assertAllowed(resourceType, CurrentActor.roles());
		MarkableScanner scanner = scannersByType().get(resourceType);
		if (scanner == null) {
			throw new IllegalArgumentException("지원하지 않는 자원 종류 : " + resourceType);
		}
		scanner.applyGhostClear(resourceId);
		log.info("[trash] ghost cleared. type={} id={}", resourceType, resourceId);
		return "redirect:/maintenance/trash";
	}
}
