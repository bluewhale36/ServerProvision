package com.example.serverprovision.management.board.service.cascade;

import com.example.serverprovision.management.bmc.entity.BoardBMC;
import com.example.serverprovision.management.bmc.repository.BmcRepository;
import com.example.serverprovision.management.bmc.service.BmcLifecycleService;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * R3-4 — {@link BmcBoardScopedChildLifecycle} 어댑터 단위 테스트.
 *
 * <p>구 {@code BoardModelLifecycleServiceTest} 의 BMC per-child cascade 검증을 본 어댑터로 분산 흡수.
 * R5-3 — 위임 대상이 {@code BmcService} → {@link BmcLifecycleService}(1-arg)로 전환됐다. softDelete/restore 는
 * boardId 없이 {@code (bmcId)} 1-arg, 라벨 고정 접두 {@code "BMC: "}.</p>
 */
@ExtendWith(MockitoExtension.class)
class BmcBoardScopedChildLifecycleTest {

    private static final Long BOARD_ID = 7L;

    @Mock BmcRepository bmcRepository;
    @Mock BmcLifecycleService bmcLifecycleService;

    BmcBoardScopedChildLifecycle adapter;

    @BeforeEach
    void initAdapter() {
        adapter = new BmcBoardScopedChildLifecycle(bmcRepository, bmcLifecycleService);
    }

    // ==== helper =====================================================

    private BoardModel parent(boolean enabled, boolean deprecated) {
        BoardModel p = BoardModel.builder()
                .id(BOARD_ID).vendor(Vendor.GIGABYTE).modelName("P13R-E")
                .ownEnabled(enabled).ownDeprecated(deprecated).isDeleted(false)
                .build();
        p.recomputeEffective();
        return p;
    }

    /**
     * 정상 trashed 자식. soft-deleted 면 trashedAt/trashedPath 가 채워져 있어 {@link
     * com.example.serverprovision.global.trash.GhostEvaluator#isGhost} 가 조건2(trashedAt!=null)에서 false 를
     * 반환한다(ghost 아님 → cascade restore 대상).
     */
    private BoardBMC bmc(Long id, BoardModel parent, boolean deleted) {
        BoardBMC b = BoardBMC.builder()
                .id(id).boardModel(parent).name("BMC-" + id).version("2." + id)
                .treeRootPath("/fw/bmc/" + id).legacyFilePath("/fw/bmc/" + id).boardModelIdMirror(BOARD_ID)
                .entrypointRelativePath("flash.nsh")
                .manifestHash("hash").markerSignature("sig").fileCount(2).totalBytes(128L)
                .ownEnabled(true).ownDeprecated(false).isDeleted(deleted)
                // 정상 trashed 자식은 trashedAt 이 채워져 있으므로 isGhost 조건2 에서 false (ghost 아님).
                .trashedAt(deleted ? Instant.now() : null)
                .trashedPath(deleted ? "/trash/bmc/" + id : null)
                .build();
        b.recomputeEffective();
        return b;
    }

    /**
     * MK3-1 ghost 자식. isDeleted=true + trashedAt/trashedPath=null + 존재하지 않는 resourcePath →
     * isGhost==true. Fix A 회귀 검증용 — cascade restore 가 건너뛰어야 한다.
     */
    private BoardBMC ghostBmc(Long id, BoardModel parent) {
        BoardBMC b = BoardBMC.builder()
                .id(id).boardModel(parent).name("BMC-" + id).version("2." + id)
                .treeRootPath("/nonexistent/ghost-bmc-" + id)   // Files.notExists → ghost
                .legacyFilePath("/nonexistent/ghost-bmc-" + id).boardModelIdMirror(BOARD_ID)
                .entrypointRelativePath("flash.nsh")
                .manifestHash("hash").markerSignature("sig").fileCount(2).totalBytes(128L)
                .ownEnabled(true).ownDeprecated(false).isDeleted(true)
                .build();   // trashedAt / trashedPath 미설정 = null
        b.recomputeEffective();
        return b;
    }

    // ==== recomputeEffective — 활성 자식만 재계산, soft-deleted 제외 ====

    @Test
    @DisplayName("recomputeEffective : 활성 자식만 effective 재계산(부모 비활성 반영), soft-deleted 자식은 제외")
    void recomputeEffective_onlyActiveChildren() {
        BoardModel p = parent(true, false);
        BoardBMC active = bmc(201L, p, false);
        BoardBMC deleted = bmc(202L, p, true);
        p.toggleEnabled();   // 부모 비활성 전이
        given(bmcRepository.findAllByBoardModel_Id(BOARD_ID))
                .willReturn(List.of(active, deleted));

        adapter.recomputeEffective(BOARD_ID);

        assertThat(active.isEnabled()).isFalse();
        assertThat(active.isOwnEnabled()).isTrue();
        assertThat(deleted.isEnabled()).isTrue();   // soft-deleted → 제외
    }

    // ==== softDeleteActive — service.softDelete(bmcId) [1-arg] ====

    @Test
    @DisplayName("softDeleteActive : 활성 자식 각각 service.softDelete(bmcId) 1-arg 위임")
    void softDeleteActive_delegatesOneArg() {
        BoardModel p = parent(true, false);
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(BOARD_ID))
                .willReturn(List.of(bmc(201L, p, false), bmc(202L, p, false)));

        adapter.softDeleteActive(BOARD_ID);

        verify(bmcLifecycleService).softDelete(201L);
        verify(bmcLifecycleService).softDelete(202L);
    }

    @Test
    @DisplayName("softDeleteActive : 활성 자식 없으면 service 미호출")
    void softDeleteActive_noActive_skips() {
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(BOARD_ID))
                .willReturn(List.of());

        adapter.softDeleteActive(BOARD_ID);

        verify(bmcLifecycleService, never()).softDelete(org.mockito.ArgumentMatchers.anyLong());
    }

    // ==== restoreDeleted — soft-deleted 자식 → service.restore + count ====

    @Test
    @DisplayName("restoreDeleted : soft-deleted 자식 각각 service.restore(bmcId) 위임 + 복구 수 반환")
    void restoreDeleted_delegatesAndCounts() {
        BoardModel p = parent(true, false);
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedTrue(BOARD_ID))
                .willReturn(List.of(bmc(201L, p, true), bmc(202L, p, true)));

        int restored = adapter.restoreDeleted(BOARD_ID);

        assertThat(restored).isEqualTo(2);
        verify(bmcLifecycleService).restore(201L);
        verify(bmcLifecycleService).restore(202L);
    }

    @Test
    @DisplayName("restoreDeleted : soft-deleted 자식 없으면 0 반환, service 미호출")
    void restoreDeleted_none_returnsZero() {
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedTrue(BOARD_ID)).willReturn(List.of());

        assertThat(adapter.restoreDeleted(BOARD_ID)).isZero();
        verify(bmcLifecycleService, never()).restore(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    @DisplayName("restoreDeleted(Fix A) : ghost 자식은 건너뛰고 정상 trashed 자식만 복구 (catch-22 차단)")
    void restoreDeleted_skipsGhostChild() {
        BoardModel p = parent(true, false);
        BoardBMC normal = bmc(201L, p, true);   // 정상 trashed (trashedAt non-null)
        BoardBMC ghost = ghostBmc(202L, p);     // ghost (trashedAt=null, resourcePath 부재)
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedTrue(BOARD_ID))
                .willReturn(List.of(normal, ghost));

        int restored = adapter.restoreDeleted(BOARD_ID);

        assertThat(restored).isEqualTo(1);
        verify(bmcLifecycleService).restore(201L);                       // 정상만 복구
        verify(bmcLifecycleService, never()).restore(202L);              // ghost 미복구
    }

    // ==== hasAny ====

    @Test
    @DisplayName("hasAny : 자식(삭제 포함) 존재 → true")
    void hasAny_whenChildrenExist_true() {
        BoardModel p = parent(true, false);
        given(bmcRepository.findAllByBoardModel_Id(BOARD_ID))
                .willReturn(List.of(bmc(201L, p, true)));

        assertThat(adapter.hasAny(BOARD_ID)).isTrue();
    }

    @Test
    @DisplayName("hasAny : 자식 없음 → false")
    void hasAny_whenEmpty_false() {
        given(bmcRepository.findAllByBoardModel_Id(BOARD_ID)).willReturn(List.of());

        assertThat(adapter.hasAny(BOARD_ID)).isFalse();
    }

    // ==== deletedLabels — "BMC: " 접두 ====

    @Test
    @DisplayName("deletedLabels : soft-deleted 자식 이름을 'BMC: ' 접두로 포맷")
    void deletedLabels_formatsWithPrefix() {
        BoardModel p = parent(true, false);
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedTrue(BOARD_ID))
                .willReturn(List.of(bmc(201L, p, true), bmc(202L, p, true)));

        List<String> labels = adapter.deletedLabels(BOARD_ID);

        assertThat(labels).containsExactly("BMC: BMC-201", "BMC: BMC-202");
    }

    @Test
    @DisplayName("deletedLabels : soft-deleted 자식 없으면 빈 리스트")
    void deletedLabels_empty() {
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedTrue(BOARD_ID)).willReturn(List.of());

        assertThat(adapter.deletedLabels(BOARD_ID)).isEmpty();
    }

    // ==== boardIdsUsedBy (HF74) =======================================

    @Test
    @DisplayName("boardIdsUsedBy : 진행 중인 프로비저닝이 쓰는 살아 있는 자식의 메인보드만 답한다. 휴지통의 자식은 세지 않는다")
    void boardIdsUsedBy_onlyLiveChildren() {
        com.example.serverprovision.global.lifecycle.RunningResources running = new com.example.serverprovision.global.lifecycle.RunningResources(java.util.Set.of(
                new com.example.serverprovision.global.trash.ResourceKey(com.example.serverprovision.global.marker.ResourceType.BMC_FIRMWARE, 1L)));
        BoardModel parent = parent(true, false);
        given(bmcRepository.findAllById(java.util.Set.of(1L))).willReturn(List.of(bmc(1L, parent, false)), List.of(bmc(1L, parent, true)));

        assertThat(adapter.boardIdsUsedBy(running)).containsExactly(BOARD_ID);
        assertThat(adapter.boardIdsUsedBy(running)).isEmpty();
    }
}
