package com.example.serverprovision.management.board.service.cascade;

import com.example.serverprovision.global.lifecycle.RunningResources;
import com.example.serverprovision.global.trash.GhostEvaluator;
import com.example.serverprovision.management.board.service.BoardScopedChildLifecycle;
import com.example.serverprovision.management.subprogram.entity.Subprogram;
import com.example.serverprovision.management.subprogram.repository.SubprogramRepository;
import com.example.serverprovision.management.subprogram.service.SubprogramLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * R3-4 — BoardModel cascade 의 Subprogram(Driver / Utility) 자식 어댑터.
 * {@code BoardModelLifecycleService} 의 Subprogram 전용 3-블록 복붙을 흡수. {@code @Order(30)} 로 순회 말미 고정.
 *
 * <p>BIOS / BMC 와의 비대칭을 어댑터 내부로 흡수 :
 * <ul>
 *   <li>service 시그니처 — {@code subprogramLifecycleService.softDelete(spId)} / {@code restore(spId)} (1-arg,
 *       board-scoped 가 아닌 단일 인자). BIOS/BMC 의 (boardId, childId) 2-arg 와 다름.</li>
 *   <li>라벨 포맷 — {@code kind.getDisplayName() + ": " + name} (BIOS/BMC 의 고정 접두 "BIOS: "/"BMC: " 와 다름).</li>
 *   <li>repo 메서드명 — {@code findAllByBoardModel_Id} 계열(ORder/version 무관).</li>
 * </ul>
 * 공용 Subprogram(boardModel=null)은 board.id 매칭에서 자연 제외 → cascade 대상 아님.</p>
 */
@Component
@RequiredArgsConstructor
@Order(30)
@Slf4j
public class SubprogramBoardScopedChildLifecycle implements BoardScopedChildLifecycle {

	private final SubprogramRepository subprogramRepository;
	private final SubprogramLifecycleService subprogramLifecycleService;

	@Override
	public void recomputeEffective(Long boardId) {
		subprogramRepository.findAllByBoardModel_Id(boardId).stream()
				.filter(s -> !s.isDeleted()).forEach(Subprogram::recomputeEffective);
	}

	@Override
	public void softDeleteActive(Long boardId) {
		subprogramRepository.findAllByBoardModel_IdAndIsDeletedFalse(boardId)
				.forEach(sp -> subprogramLifecycleService.softDelete(sp.getId()));
	}

	@Override
	public int restoreDeleted(Long boardId) {
		int restored = 0;
		for (Subprogram sp : subprogramRepository.findAllByBoardModel_IdAndIsDeletedTrue(boardId)) {
			// ghost(FS 소실 dead row)는 복구 불가 → cascade 에서 건너뜀(부모 restore 차단 방지). 정리는 휴지통/purge.
			if (GhostEvaluator.isGhost(sp)) {
				log.warn("[cascade.ghostSkip] resource=SUBPROGRAM#{} parent=BOARD_MODEL#{} reason=ghost_fs_lost outcome=skipped",
						sp.getId(), boardId);
				continue;
			}
			subprogramLifecycleService.restore(sp.getId());
			restored++;
		}
		return restored;
	}

	/** 드라이버와 유틸리티는 휴지통 이동을 막는 대상이 아니다(HF74 의 범위는 펌웨어와 ISO). */
	@Override
	public Set<Long> boardIdsUsedBy(RunningResources running) {
		return Set.of();
	}

	@Override
	public boolean hasAny(Long boardId) {
		return !subprogramRepository.findAllByBoardModel_Id(boardId).isEmpty();
	}

	@Override
	public List<String> deletedLabels(Long boardId) {
		List<String> labels = new ArrayList<>();
		subprogramRepository.findAllByBoardModel_IdAndIsDeletedTrue(boardId)
				.forEach(sp -> labels.add(sp.getKind().getDisplayName() + ": " + sp.getName()));
		return labels;
	}
}
