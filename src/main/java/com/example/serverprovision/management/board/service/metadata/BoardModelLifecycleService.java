package com.example.serverprovision.management.board.service.metadata;

import com.example.serverprovision.global.lifecycle.LifecycleVersionLock;
import com.example.serverprovision.global.lifecycle.LifecycleService;
import com.example.serverprovision.global.lifecycle.RunningResourceProbe;
import com.example.serverprovision.global.lifecycle.RunningResources;
import com.example.serverprovision.global.lifecycle.exception.ResourceInUseException;
import com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.DuplicateBoardModelException;
import com.example.serverprovision.management.board.exception.IllegalBoardModelStateException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.management.board.service.BoardScopedChildLifecycle;
import com.example.serverprovision.management.board.service.purge.BoardModelPurgeGuard;
import com.example.serverprovision.management.common.dto.response.RestoreResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * R3-3 — BoardModelService 3분할 중 <b>lifecycle 상태 전이</b> 책임. {@link LifecycleService} 구현.
 *
 * <ul>
 *   <li>toggle / deprecate / undeprecate — 부모 own flip + 자식 effective 재계산(cascadeRecompute).</li>
 *   <li>softDelete / restore — 자식 BIOS/BMC/Subprogram 동반 trash 이동·복구.</li>
 *   <li>purge — 자식 잔존 검사 후 영구 삭제(자원명 확인은 UserPurgeService, HF31).</li>
 * </ul>
 *
 * <p>R3-4 — 자식 cascade 를 {@link BoardScopedChildLifecycle} 다형 순회로 통일. 기존 자식 BIOS/BMC/Subprogram
 * repository·service 직접 주입(7 필드)을 {@code List<BoardScopedChildLifecycle>} 1 필드로 대체. 자식 1종 추가 시
 * 어댑터 1개 등록만으로 5 메서드(cascadeRecompute / softDelete / restore / purge / findDeletedChildLabels)에
 * 합류(Open/Closed). 순회 순서는 어댑터의 {@code @Order}(BIOS→BMC→Subprogram)로 고정 — 기존 동반 순서·라벨
 * 순서 보존. 어댑터의 자식 service 는 eager 주입 — 구 @Lazy(speculative)는 진짜 순환 부재 확인 후 제거
 * (cascade 경로에 자식→Board 되돌이 의존 0, 실제 순환은 SoftDeleteIntentService 에서 차단, bootRun 실측 0).
 * scanner ObjectProvider 제거는 <b>R7-3</b> 에서 완료 — service→verifier 변 절단(TypedNameGuard)으로 순환 소멸,
 * eager 직접 주입 환원.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BoardModelLifecycleService implements LifecycleService {

	private final BoardModelRepository boardModelRepository;
	// R3-4 — board-scoped 자식(BIOS/BMC/Subprogram) cascade 어댑터. @Order 로 순회 순서 고정.
	private final List<BoardScopedChildLifecycle> children;
	private final RunningResourceProbe runningResources;
	private final BoardModelPurgeGuard purgeGuard;
	private final BiosFirmwareUseProbe firmwareUseProbe;
	private final LifecycleVersionLock versionLock;

	/**
	 * R4-1 — Board 활성/비활성 토글 + 자식 effective 재계산 (양방향).
	 * <p>부모 own_enabled flip 후 자식 effective 를 재계산한다. own 은 건드리지 않으므로, 부모 비활성 시
	 * 자식이 강제 비활성되고 부모 활성 시 own_enabled=true 자식만 자동 복원된다 (기존 enable early-return 제거).</p>
	 */
	@Override
	@Transactional
	public void toggleEnabled(Long id) {
		BoardModel parent = BoardModelGuards.requireActiveBoard(boardModelRepository, id);
		parent.toggleEnabled();
		cascadeRecompute(id);
		log.info("[lifecycle.toggle] resource=BOARD_MODEL#{} enabled={} outcome=toggled", id, parent.isEnabled());
	}

	/**
	 * R4-1 — Board deprecate + 자식 effective 재계산.
	 */
	@Override
	@Transactional
	public void deprecate(Long id) {
		BoardModel parent = BoardModelGuards.requireActiveBoard(boardModelRepository, id);
		parent.deprecate();
		cascadeRecompute(id);
		log.info("[lifecycle.deprecate] resource=BOARD_MODEL#{} outcome=deprecated", id);
	}

	/**
	 * R4-1 — Board undeprecate + 자식 effective 재계산.
	 * <p>own 불변 → 운영자가 직접 deprecate 한 자식(own_deprecated=true)은 보존, 부모 추종 자식
	 * (own_deprecated=false)만 활성 복원. 기존 "deprecated 자식 전량 환원" 결함 해소.</p>
	 */
	@Override
	@Transactional
	public void undeprecate(Long id) {
		BoardModel parent = BoardModelGuards.requireActiveBoard(boardModelRepository, id);
		parent.undeprecate();
		cascadeRecompute(id);
		log.info("[lifecycle.undeprecate] resource=BOARD_MODEL#{} outcome=undeprecated", id);
	}

	/**
	 * R4-1 — board-scoped 자식(BIOS / BMC / Subprogram) 의 effective(is_enabled/is_deprecated) 재계산.
	 * R3-4 — 자식 3종 복붙을 어댑터 다형 순회로 통일. own 보존, 부모 effective 변화만 반영. 휴지통(soft-deleted)
	 * 자식은 restore 시 개별 재계산되므로 어댑터가 제외. 공용 Subprogram(boardModel=null)은 어댑터 내부에서 자연 제외.
	 */
	private void cascadeRecompute(Long id) {
		children.forEach(child -> child.recomputeEffective(id));
	}

	/**
	 * 휴지통 이동이 막힌 메인보드와 그 사유. 하위 펌웨어가 BIOS 자료 수집이나 진행 중인 프로비저닝에 쓰이는 동안 막는다.
	 * 화면의 비활성과 서버의 가드가 이 답을 함께 쓴다.
	 */
	public Map<Long, String> softDeleteBlockReasons(Collection<Long> ids) {
		RunningResources running = runningResources.current();
		Set<Long> used = children.stream().flatMap(child -> child.boardIdsUsedBy(running).stream()).collect(Collectors.toSet());
		Map<Long, String> reasons = new HashMap<>();
		for (Long id : ids) {
			firmwareUseProbe.boardInUseReason(id)
					.or(() -> used.contains(id) ? Optional.of(RunningResources.blockReason("이 메인보드의 펌웨어를")) : Optional.empty())
					.ifPresent(reason -> reasons.put(id, reason));
		}
		return reasons;
	}

	private Optional<String> softDeleteBlockReason(Long id) {
		return Optional.ofNullable(softDeleteBlockReasons(List.of(id)).get(id));
	}

	/**
	 * S5-2-3 정합화 — Board soft-delete + 자식 BIOS / BMC / Subprogram 동반 trash 이동.
	 * <p>R3-4 — 자식 동반 trash 이동을 어댑터 다형 순회로 위임(어댑터가 자식 service.softDelete 호출).
	 * board.softDelete 前에 자식부터(기존 순서 보존). 이미 삭제된 자식은 어댑터가 활성만 선별해 건드리지 않는다.</p>
	 */
	@Override
	@Transactional
	public void softDelete(Long id) {
		BoardModel board = BoardModelGuards.requireActiveBoard(boardModelRepository, id);
		softDeleteBlockReason(id).ifPresent(reason -> {
			throw new ResourceInUseException(reason);
		});
		// 자식 파일을 옮긴 뒤 커밋에서 부모 행이 충돌하면 DB 만 되돌아가고 파일은 휴지통에 남는다. 부모를 먼저 차지한다.
		versionLock.claimBeforeFileChange(board);
		children.forEach(child -> child.softDeleteActive(id));
		// Board 자체 — 메타 자원 lifecycle 메타만 갱신 (자식 동반 이동 後).
		board.softDelete();
		board.markTrashed(null);
	}

	/**
	 * S5-2-3 — Board restore + 하위 BIOS / BMC / Subprogram 일괄 복구 옵션.
	 *
	 * <p>cascade=true 면 soft-deleted 자식을 일괄 복구. R3-4 — 자식 복구를 어댑터 다형 순회로 위임하고 복구 수를
	 * 합산. 각 자식의 restore 는 자식 service 위임(duplicate version 검증 재사용). 자식 복구 중 활성 자원과
	 * 충돌하면 해당 service 가 Duplicate*Exception 던지고 {@code @Transactional} 전체 롤백.</p>
	 */
	@Override
	@Transactional
	public RestoreResponse restore(Long id, boolean cascade) {
		BoardModel board = boardModelRepository.findByIdAndIsDeletedTrue(id)
				.orElseThrow(() -> new IllegalBoardModelStateException(
						"이미 활성 상태이거나 존재하지 않는 메인보드 모델입니다. id=" + id));
		// 복구하려는 (vendor, modelName) 조합이 이미 활성으로 존재하면 충돌
		if (boardModelRepository.existsByVendorAndModelNameAndIsDeletedFalse(board.getVendor(), board.getModelName())) {
			throw new DuplicateBoardModelException(board.getVendor(), board.getModelName());
		}
		versionLock.claimBeforeFileChange(board);
		board.restore();
		board.clearTrashed();  // S5-2-3 — 메타 자원 lifecycle 메타 초기화.
		if (!cascade) {
			return RestoreResponse.none();
		}
		// R3-1 — board-scoped 자식 동반 복구 (board.restore 後 → R2-2-1 부모가드 통과). 활성 동일키 충돌 시 전체 롤백.
		int restored = children.stream().mapToInt(child -> child.restoreDeleted(id)).sum();
		log.info("[restore] BoardModel id={} cascade=true → 하위 자원 {}건 복구", id, restored);
		return new RestoreResponse(restored);
	}

	/**
	 * S5-2+ — 휴지통 cascade preview 용 — 본 보드에 종속된 soft-deleted BIOS / BMC / Subprogram 이름 라벨.
	 * R3-4 — 어댑터 다형 순회로 라벨 수집(도메인별 접두/포맷은 어댑터 내부). 순서는 @Order 고정.
	 * 호출자 : BoardModelMarkableScanner.findDeletedChildLabels. (LifecycleService 인터페이스 외 Board 고유 메서드.)
	 */
	public List<String> findDeletedChildLabels(Long boardId) {
		return children.stream()
				.flatMap(child -> child.deletedLabels(boardId).stream())
				.toList();
	}

	/**
	 * S5-2+ — 휴지통 직진입 영구 삭제 (typed-name 검증 우회). 휴지통 페이지에서 호출.
	 * <p>제약 : {@link BoardModelPurgeGuard} 가 막는 참조(자식 · 서버 하드웨어 기록 · BIOS 세팅 템플릿)가 남아 있으면 거절.</p>
	 */
	@Override
	@Transactional
	public void purge(Long id) {
		BoardModel board = boardModelRepository.findByIdAndIsDeletedTrue(id)
				.orElseThrow(() -> new IllegalBoardModelStateException(
						"삭제된 항목만 영구 삭제할 수 있습니다. id=" + id));
		purge(board);
	}

	/**
	 * 공통 hard-delete 본체 — 영구 삭제 판정({@link BoardModelPurgeGuard}) 뒤 DB row 제거.
	 * HF26 — 자식 잔존만 보던 판정에 서버 하드웨어 기록 · BIOS 세팅 템플릿을 더했다. 판정은 [영구 삭제] 버튼 사전 차단과 공유한다.
	 */
	private void purge(BoardModel board) {
		Long id = board.getId();
		purgeGuard.assertPurgeable(id);
		boardModelRepository.delete(board);
		log.info("[lifecycle.purge] resource=BOARD_MODEL#{} outcome=purged", id);
	}
}
