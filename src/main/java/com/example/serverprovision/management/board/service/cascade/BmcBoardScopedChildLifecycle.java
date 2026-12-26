package com.example.serverprovision.management.board.service.cascade;

import com.example.serverprovision.global.lifecycle.RunningResources;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.GhostEvaluator;
import com.example.serverprovision.management.bmc.entity.BoardBMC;
import com.example.serverprovision.management.bmc.repository.BmcRepository;
import com.example.serverprovision.management.bmc.service.BmcLifecycleService;
import com.example.serverprovision.management.board.service.BoardScopedChildLifecycle;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * R3-4 — BoardModel cascade 의 BMC 자식 어댑터. {@code BoardModelLifecycleService} 의 BMC 전용
 * 3-블록 복붙을 흡수. {@code @Order(20)} 로 기존 순회 순서(BIOS → BMC → Subprogram) 중간 고정.
 *
 * <p>{@code BmcLifecycleService} 는 eager 주입 — 구 {@code @Lazy}(speculative) 제거. 사유는 BIOS 어댑터와 동일
 * (cascade 경로에 진짜 순환 없음, 실측 bootRun 순환 0). 구조는 BIOS 어댑터와 동형(IN_TREE 자식).</p>
 *
 * <p>R5-3 — 위임 대상을 {@code BmcService} → {@link BmcLifecycleService}(1-arg)로 전환. softDelete/restore 는
 * boardId 인자 없이 bmcId 만 넘기고, 부모는 lifecycle service 가 entity 관계로 내부 resolve.</p>
 */
@Component
@RequiredArgsConstructor
@Order(20)
@Slf4j
public class BmcBoardScopedChildLifecycle implements BoardScopedChildLifecycle {

	private final BmcRepository bmcRepository;
	private final BmcLifecycleService bmcLifecycleService;

	@Override
	public void recomputeEffective(Long boardId) {
		bmcRepository.findAllByBoardModel_Id(boardId).stream()
				.filter(b -> !b.isDeleted()).forEach(BoardBMC::recomputeEffective);
	}

	@Override
	public void softDeleteActive(Long boardId) {
		bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(boardId)
				.forEach(bmc -> bmcLifecycleService.softDelete(bmc.getId()));
	}

	@Override
	public int restoreDeleted(Long boardId) {
		int restored = 0;
		for (BoardBMC bmc : bmcRepository.findAllByBoardModel_IdAndIsDeletedTrue(boardId)) {
			// ghost(FS 소실 dead row)는 복구 불가 → cascade 에서 건너뜀(부모 restore 차단 방지). 정리는 휴지통/purge.
			if (GhostEvaluator.isGhost(bmc)) {
				log.warn("[cascade.ghostSkip] resource=BMC_FIRMWARE#{} parent=BOARD_MODEL#{} reason=ghost_fs_lost outcome=skipped",
						bmc.getId(), boardId);
				continue;
			}
			bmcLifecycleService.restore(bmc.getId());
			restored++;
		}
		return restored;
	}

	@Override
	public Set<Long> boardIdsUsedBy(RunningResources running) {
		return bmcRepository.findAllById(running.idsOf(ResourceType.BMC_FIRMWARE)).stream()
				.filter(firmware -> !firmware.isDeleted())
				.map(firmware -> firmware.getBoardModel().getId())
				.collect(Collectors.toSet());
	}

	@Override
	public boolean hasAny(Long boardId) {
		return !bmcRepository.findAllByBoardModel_Id(boardId).isEmpty();
	}

	@Override
	public List<String> deletedLabels(Long boardId) {
		List<String> labels = new ArrayList<>();
		bmcRepository.findAllByBoardModel_IdAndIsDeletedTrue(boardId)
				.forEach(bmc -> labels.add("BMC: " + bmc.getName()));
		return labels;
	}
}
