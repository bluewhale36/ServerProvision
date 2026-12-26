package com.example.serverprovision.management.bios.service;

import com.example.serverprovision.global.exception.ChildLifecycleBlockedByParentException;
import com.example.serverprovision.global.lifecycle.DeleteAction;
import com.example.serverprovision.global.lifecycle.LifecycleService;
import com.example.serverprovision.global.lifecycle.RunningResourceProbe;
import com.example.serverprovision.global.lifecycle.SoftDeleteIntentService;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.TrashLifecycleService;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.exception.DuplicateBiosVersionException;
import com.example.serverprovision.management.bios.exception.IllegalBiosStateException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.management.common.dto.response.RestoreResponse;
import com.example.serverprovision.management.common.filesystem.service.BundleTreeCleanupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * R4-3 — BIOS 의 lifecycle 책임 단일 service. {@link LifecycleService} 구현체.
 *
 * <p>BIOS 는 leaf 자원(자식 없음)이므로 interface 의 default {@code restore(Long)} 가 자연 활용되고,
 * {@code restore(Long, boolean cascade)} 의 cascade 인자는 받지만 자식 0 복구 → {@link RestoreResponse#none()}
 * 반환(silent 무시가 아닌 자연 무모순).</p>
 *
 * <p>R4-3 1-arg 재성형 — 기존 2-arg {@code (boardId, biosId)} 를 {@link LifecycleService} 시그니처에 맞춰
 * 1-arg {@code (biosId)} 로 재성형했다. 부모 BoardModel 은 URL boardId 대신 {@code bios.getBoardModel()} 로
 * 내부 resolve 한다({@code IsoLifecycleService} 가 {@code iso.getOsMetadata()} 로 하는 형태 미러).</p>
 *
 * <p>URL forging 가드 — controller 가 endpoint 진입 시 {@link #assertBelongsToBoard(Long, Long)} 를
 * lifecycle 메서드 호출 전에 호출. URL 의 boardId 와 entity 의 부모 id 일치 검증.</p>
 *
 * <p>자원명 확인은 이 서비스가 하지 않는다 — 사용자 영구 삭제는 {@code UserPurgeService} 가 확인한 뒤 PurgeExecutor 를 거쳐
 * {@link #purge} 에 닿는다(HF31). TypedNameVerifier 빈 · scanner 를 주입하지 않으므로 생성자 순환이 생기지 않는다(R7 산출 보존).</p>
 *
 * <p>의존 그래프 — 단방향 : {@code BiosRegistrationService}(REPLACE 시 purge)·{@code BoardBiosMarkableScanner}·
 * {@code BiosBoardScopedChildLifecycle}(cascade) 가 본 service 를 위임 호출한다. 본 service 는 그들을 역참조하지 않는다.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BiosLifecycleService implements LifecycleService {

	private static final String IN_USE_SUBJECT = "이 펌웨어를";

	private final BiosRepository biosRepository;
	private final BoardModelRepository boardModelRepository;
	private final TrashLifecycleService trashLifecycleService;
	private final BiosFirmwareUseProbe firmwareUseProbe;
	private final RunningResourceProbe runningResources;
	private final SoftDeleteIntentService softDeleteIntentService;
	private final BundleTreeCleanupService bundleTreeCleanupService;
	private final BiosPurgeGuard purgeGuard;

	// ==== URL forging 가드 (controller 가 lifecycle 호출 직전에 호출) =========

	/**
	 * URL 의 {@code boardId} path variable 과 BIOS entity 의 부모 id 일치 검증.
	 * 사용자가 URL 을 forging 해 다른 보드의 BIOS 에 접근 시도하면 차단.
	 *
	 * @throws BiosNotFoundException entity 부재 또는 부모 mismatch
	 */
	public void assertBelongsToBoard(Long biosId, Long expectedBoardId) {
		BoardBIOS bios = biosRepository.findById(biosId)
				.orElseThrow(() -> new BiosNotFoundException(expectedBoardId, biosId));
		if (!bios.getBoardModel().getId().equals(expectedBoardId)) {
			throw new BiosNotFoundException(expectedBoardId, biosId);
		}
	}

	// ==== enabled 토글 =================================================

	/**
	 * S5-2-3-1 — 자식 BIOS 단독 toggle. 부모 가드 : 부모 Board 가 비활성/Deprecated/Deleted 면 enable 거절.
	 */
	@Override
	@Transactional
	public void toggleEnabled(Long biosId) {
		BoardBIOS bios = requireLiveBios(biosId);
		boolean nextEnabled = !bios.isEnabled();
		if (nextEnabled) {
			BoardModel parent = loadParent(bios);
			String parentState = parent.childEnableBlockReason();   // R2-2 — SSOT (DELETED comprehensive)
			if (parentState != null) {
				throw new ChildLifecycleBlockedByParentException(
						ResourceType.BOARD_MODEL,
						parent.getId(), parentState,
						ResourceType.BIOS_BUNDLE,
						biosId, "enable",
						parent.displayName()
				);
			}
		}
		bios.toggleEnabled();
		log.info("[lifecycle.toggle] resource=BIOS_BUNDLE#{} enabled={} outcome=toggled", biosId, nextEnabled);
	}

	// ==== soft delete / restore ========================================

	/**
	 * 휴지통 이동이 막힌 펌웨어와 그 사유. BIOS 자료 수집과 진행 중인 프로비저닝을 함께 본다.
	 * 화면의 비활성과 서버의 가드({@link #rejectIfInUse})가 이 답을 함께 쓴다.
	 */
	public Map<Long, String> softDeleteBlockReasons(Collection<Long> biosIds) {
		Map<Long, String> reasons = new HashMap<>(
				runningResources.current().blockReasons(ResourceType.BIOS_BUNDLE, biosIds, IN_USE_SUBJECT));
		biosIds.forEach(id -> firmwareUseProbe.inUseReason(id).ifPresent(reason -> reasons.put(id, reason)));
		return reasons;
	}

	/**
	 * MK3 — soft-delete BIOS. 도메인 가드 후 공통 trash 흐름 위임. MK3-2 사전조건 검사 포함.
	 */
	@Override
	@Transactional
	public void softDelete(Long biosId) {
		BoardBIOS bios = requireLiveBios(biosId);
		rejectIfInUse(biosId);
		// MK3-2 (DCM3-2.1) — Files.exists 사전조건. flag false 면 통과.
		softDeleteIntentService.checkPrecondition(bios);
		trashLifecycleService.softDeleteToTrash(bios);
	}

	/**
	 * MK3-2 (DCM3-2.3 ~ 2.5) — softDelete reject modal 의 두 번째 호출 진입점.
	 * controller 가 token 검증 후 호출. action 에 따라 saga 또는 forced clear 분기.
	 */
	@Transactional
	public void softDeleteWithIntent(Long biosId, DeleteAction action) {
		rejectIfInUse(biosId);
		switch (action) {
			case CORRECT_PATH_THEN_DELETE -> softDeleteIntentService.reconcileThenDelete(
					ResourceType.BIOS_BUNDLE, biosId,
					() -> {
						BoardBIOS refreshed = requireLiveBios(biosId);
						trashLifecycleService.softDeleteToTrash(refreshed);
					}
			);
			case FORCED_CLEAR -> softDeleteIntentService.forcedClear(ResourceType.BIOS_BUNDLE, biosId);
		}
	}

	/**
	 * HF-1 — {@code restore(Long)} override. {@link LifecycleService} 의 default 위임은 self-invocation 이라
	 * {@code @Transactional} 프록시를 우회한다 → 본 override 가 프록시 진입점이 되어 트랜잭션을 시작한다
	 * ({@code IsoLifecycleService.restore(Long)} 와 동형). controller / scanner 의 단일 인자 restore 호출이
	 * 본 메서드를 거쳐 트랜잭션 경계 안에서 실행되도록 보장.
	 */
	@Override
	@Transactional
	public void restore(Long biosId) {
		restore(biosId, false);
	}

	/**
	 * MK3 — restore BIOS. S5-2-3-1 부모 가드 : 부모 Board 가 deleted 상태이면 자식 단독 restore 거절.
	 *
	 * <p>BIOS 는 leaf 자원 — cascade 인자 받지만 자식 0 복구라 항상 {@link RestoreResponse#none()} 반환.</p>
	 */
	@Override
	@Transactional
	public RestoreResponse restore(Long biosId, boolean cascade) {
		BoardBIOS bios = requireExistingBios(biosId);
		Long boardId = bios.getBoardModel().getId();
		BoardModel parent = boardModelRepository.findById(boardId)
				.orElseThrow(() -> new BoardModelNotFoundException(boardId));
		if (parent.blocksChildRestore()) {   // R2-2 — SSOT
			throw new ChildLifecycleBlockedByParentException(
					ResourceType.BOARD_MODEL,
					parent.getId(), "DELETED",
					ResourceType.BIOS_BUNDLE,
					biosId, "restore",
					parent.displayName()
			);
		}
		if (biosRepository.existsByBoardModel_IdAndVersionAndIsDeletedFalse(boardId, bios.getVersion())) {
			throw new DuplicateBiosVersionException(boardId, bios.getVersion());
		}
		trashLifecycleService.restoreFromTrash(
				bios, biosEntity -> Map.of(
						"boardId", String.valueOf(boardId),
						"version", biosEntity.getVersion(),
						"entrypointRelativePath",
						biosEntity.getEntrypointRelativePath() == null ? "" : biosEntity.getEntrypointRelativePath()
				)
		);
		return RestoreResponse.none();
	}

	// ==== deprecate / undeprecate ======================================

	/**
	 * MK2 — Active → Deprecated 전이. 엔티티 가드가 SoftDeleted / 이미 Deprecated 케이스를 거절.
	 * 현 시점에 SoftDeleted 자원에는 호출할 수 없으므로 {@code requireLiveBios} 사용 (삭제됨 → 409).
	 */
	@Override
	@Transactional
	public void deprecate(Long biosId) {
		requireLiveBios(biosId).deprecate();
		log.info("[lifecycle.deprecate] resource=BIOS_BUNDLE#{} outcome=deprecated", biosId);
	}

	/**
	 * MK2 — Deprecated → Active 전이. 엔티티 가드가 부적합 상태를 거절.
	 * S5-2-3-1 부모 가드 : 부모 Board 가 deprecated 또는 deleted 상태면 거절.
	 */
	@Override
	@Transactional
	public void undeprecate(Long biosId) {
		BoardBIOS bios = requireLiveBios(biosId);
		BoardModel parent = loadParent(bios);
		if (parent.blocksChildUndeprecate()) {   // R2-2 — SSOT (DEPRECATED 또는 DELETED)
			throw new ChildLifecycleBlockedByParentException(
					ResourceType.BOARD_MODEL,
					parent.getId(), parent.isDeleted() ? "DELETED" : "DEPRECATED",
					ResourceType.BIOS_BUNDLE,
					biosId, "undeprecate",
					parent.displayName()
			);
		}
		bios.undeprecate();
		log.info("[lifecycle.undeprecate] resource=BIOS_BUNDLE#{} outcome=undeprecated", biosId);
	}

	// ==== purge ========================================================

	/**
	 * 휴지통에 있는 BIOS 를 영구 삭제한다. 원래 자리의 트리와 마커를 지운 뒤 행을 지운다.
	 * 휴지통에 없는 BIOS 와 BIOS 세팅 템플릿이 기준이나 호환으로 쓰는 BIOS 는 409 로 거절한다.
	 */
	@Override
	@Transactional
	public void purge(Long biosId) {
		BoardBIOS bios = requireExistingBios(biosId);
		if (!bios.isDeleted()) {
			throw new IllegalBiosStateException(
					"휴지통에 있는 BIOS 만 영구 삭제할 수 있습니다. 먼저 삭제해야 합니다.");
		}
		purgeGuard.assertPurgeable(biosId);
		bundleTreeCleanupService.purgeOwnedTree(bios, "purgeBios");   // HF31 — 원래 경로가 이 자원의 트리일 때만
		biosRepository.delete(bios);
		renumberVersionRanks(bios.getBoardModel().getId());   // 밀집 순위 유지(E2-1-a)
		log.info("[lifecycle.purge] resource=BIOS_BUNDLE#{} outcome=purged", biosId);
	}

	/** 영구 삭제 후 밀집 재번호(E2-1-a) — 남은 전 행(삭제 포함)을 순위 순으로 1..n 재부여. */
	private void renumberVersionRanks(Long boardId) {
		int rank = 1;
		for (BoardBIOS row : biosRepository.findAllByBoardModel_IdOrderByVersionRankAsc(boardId)) {
			row.assignVersionRank(rank++);
		}
	}

	// ==== private helpers ==============================================

	/**
	 * 미삭제(live) BIOS 단건 조회. soft-deleted 자원에는 거절(409). 부모는 entity 관계로 내부 resolve 하므로
	 * boardId 인자 없이 biosId 만으로 조회한다({@code IsoLifecycleService.requireLiveIso} 미러).
	 */
	private BoardBIOS requireLiveBios(Long biosId) {
		BoardBIOS bios = biosRepository.findById(biosId)
				.orElseThrow(() -> new BiosNotFoundException(null, biosId));
		if (bios.isDeleted()) {
			throw new IllegalBiosStateException("삭제된 BIOS 에는 이 작업을 할 수 없습니다.");
		}
		return bios;
	}

	/**
	 * 상태 무관 단건 조회. restore / purge 가 soft-deleted 자원에 사용한다.
	 */
	private BoardBIOS requireExistingBios(Long biosId) {
		return biosRepository.findById(biosId)
				.orElseThrow(() -> new BiosNotFoundException(null, biosId));
	}

	/**
	 * 활성 부모 BoardModel 을 entity 관계로 resolve. toggle / undeprecate 의 부모 가드용.
	 */
	private BoardModel loadParent(BoardBIOS bios) {
		Long parentId = bios.getBoardModel().getId();
		return boardModelRepository.findById(parentId)
				.orElseThrow(() -> new BoardModelNotFoundException(parentId));
	}
	/** 다른 작업이 쓰고 있는 펌웨어는 휴지통으로 옮기지 않는다. 굽는 중에 파일이 사라지면 BMC 가 이미지를 받지 못한다. */
	private void rejectIfInUse(Long biosId) {
		Optional.ofNullable(softDeleteBlockReasons(List.of(biosId)).get(biosId)).ifPresent(reason -> {
			throw new BiosFirmwareInUseException(reason);
		});
	}
}
