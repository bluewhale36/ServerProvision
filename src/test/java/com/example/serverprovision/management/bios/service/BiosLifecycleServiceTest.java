package com.example.serverprovision.management.bios.service;

import com.example.serverprovision.global.exception.ChildLifecycleBlockedByParentException;
import com.example.serverprovision.global.exception.TypedNameMismatchException;
import com.example.serverprovision.global.lifecycle.SoftDeleteIntentService;
import com.example.serverprovision.global.trash.TrashLifecycleService;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.exception.IllegalBiosStateException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.management.common.filesystem.service.BundleTreeCleanupService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * R4-3 CP4 — BiosLifecycleService 단위 테스트.
 *
 * <p>옛 {@code BiosServiceTest} 의 lifecycle 시나리오(toggle / purge)와 {@code BiosParentGuardTest} 전체를
 * 본 file 로 이동. 시그니처가 단일 biosId 로 재성형됐고 부모 lookup 은 entity 의 {@code boardModel}
 * reference + repo 재조회로 자체 수행({@code IsoLifecycleServiceTest} 미러).</p>
 *
 * <p>typed-name purge 는 production 이 static {@code TypedNameGuard.verify} 를 쓰므로 verifier mock 이 없다 —
 * 실제 엔티티 {@code displayName()}(= name) 과의 일치/불일치로 트리거한다(R7-2 정비).</p>
 */
@ExtendWith(MockitoExtension.class)
class BiosLifecycleServiceTest {

    @Mock BiosRepository biosRepository;
    @Mock BoardModelRepository boardModelRepository;
    @Mock TrashLifecycleService trashLifecycleService;
    @Mock SoftDeleteIntentService softDeleteIntentService;
    @Mock BundleTreeCleanupService bundleTreeCleanupService;
    @Mock BiosPurgeGuard purgeGuard;
    @Mock com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe firmwareUseProbe;

    @Mock com.example.serverprovision.global.lifecycle.RunningResourceProbe runningResources;

    @org.junit.jupiter.api.BeforeEach
    void nothingIsRunning() {
        org.mockito.Mockito.lenient().when(runningResources.current()).thenReturn(new com.example.serverprovision.global.lifecycle.RunningResources(java.util.Set.of()));
    }

    @InjectMocks BiosLifecycleService biosLifecycleService;

    // ==== assertBelongsToBoard — URL forging 가드 ========================

    @Test
    @DisplayName("assertBelongsToBoard : entity 의 부모 id 와 expectedBoardId 일치 → 통과")
    void assertBelongsToBoard_matches_passes() {
        BoardModel parent = parent(2L, true, false, false);
        BoardBIOS bios = bios(5L, parent, true, false, false);
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));

        biosLifecycleService.assertBelongsToBoard(5L, 2L);
        // throw 없으면 통과
    }

    @Test
    @DisplayName("assertBelongsToBoard : URL 의 boardId 가 entity 부모 id 와 불일치 → BiosNotFoundException (forging 404)")
    void assertBelongsToBoard_mismatch_throws() {
        BoardModel parent = parent(2L, true, false, false);
        BoardBIOS bios = bios(5L, parent, true, false, false);
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));

        assertThatThrownBy(() -> biosLifecycleService.assertBelongsToBoard(5L, 999L))
                .isInstanceOf(BiosNotFoundException.class);
    }

    @Test
    @DisplayName("assertBelongsToBoard : entity 부재 → BiosNotFoundException")
    void assertBelongsToBoard_missing_throws() {
        given(biosRepository.findById(404L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> biosLifecycleService.assertBelongsToBoard(404L, 2L))
                .isInstanceOf(BiosNotFoundException.class);
    }

    // ==== toggleEnabled ================================================

    @Test
    @DisplayName("toggleEnabled(happy) : 활성 BIOS disable 은 부모 상태 무관 자유")
    void toggleEnabled_disable_free() {
        BoardModel parent = parent(2L, true, false, false);
        BoardBIOS bios = bios(5L, parent, true, false, false);
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));

        biosLifecycleService.toggleEnabled(5L);

        assertThat(bios.isEnabled()).isFalse();
    }

    @Test
    @DisplayName("toggleEnabled(fail) : 삭제된 BIOS 에는 IllegalBiosStateException")
    void toggleEnabled_deleted_throws() {
        BoardModel parent = parent(2L, true, false, false);
        BoardBIOS bios = bios(5L, parent, true, false, true);   // soft-deleted
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));

        assertThatThrownBy(() -> biosLifecycleService.toggleEnabled(5L))
                .isInstanceOf(IllegalBiosStateException.class);
    }

    @Test
    @DisplayName("toggle enable 시도 — 부모 Board disabled 면 거절 (ChildLifecycleBlockedByParentException)")
    void toggleEnable_parentDisabled_rejects() {
        BoardModel parent = parent(2L, false, false, false);    // disabled
        BoardBIOS bios = bios(5L, parent, false, false, false);
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));
        given(boardModelRepository.findById(2L)).willReturn(Optional.of(parent));

        assertThatThrownBy(() -> biosLifecycleService.toggleEnabled(5L))
                .isInstanceOf(ChildLifecycleBlockedByParentException.class)
                .extracting("parentState").isEqualTo("DISABLED");
        assertThat(bios.isEnabled()).isFalse();
    }

    // ==== undeprecate — 부모 가드 ======================================

    @Test
    @DisplayName("undeprecate 시도 — 부모 Board deprecated 면 거절")
    void undeprecate_parentDeprecated_rejects() {
        BoardModel parent = parent(2L, true, true, false);
        BoardBIOS bios = bios(5L, parent, true, true, false);
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));
        given(boardModelRepository.findById(2L)).willReturn(Optional.of(parent));

        assertThatThrownBy(() -> biosLifecycleService.undeprecate(5L))
                .isInstanceOf(ChildLifecycleBlockedByParentException.class)
                .extracting("parentState").isEqualTo("DEPRECATED");
    }

    @Test
    @DisplayName("undeprecate — 부모 Board active 면 OK")
    void undeprecate_parentActive_succeeds() {
        BoardModel parent = parent(2L, true, false, false);
        BoardBIOS bios = bios(5L, parent, true, true, false);
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));
        given(boardModelRepository.findById(2L)).willReturn(Optional.of(parent));

        biosLifecycleService.undeprecate(5L);

        assertThat(bios.isDeprecated()).isFalse();
    }

    // ==== restore — 부모 가드 ==========================================

    @Test
    @DisplayName("restore 시도 — 부모 Board deleted 면 거절")
    void restore_parentDeleted_rejects() {
        BoardModel parent = parent(2L, true, false, true);      // deleted
        BoardBIOS bios = bios(5L, parent, true, false, true);
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));
        given(boardModelRepository.findById(2L)).willReturn(Optional.of(parent));

        assertThatThrownBy(() -> biosLifecycleService.restore(5L))
                .isInstanceOf(ChildLifecycleBlockedByParentException.class)
                .extracting("parentState").isEqualTo("DELETED");
    }

    @Test
    @DisplayName("restore — 부모 active + 활성 버전 충돌 없음 → trash service 위임")
    void restore_parentActive_delegatesToTrash() {
        BoardModel parent = parent(2L, true, false, false);
        BoardBIOS bios = bios(5L, parent, true, false, true);   // soft-deleted
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));
        given(boardModelRepository.findById(2L)).willReturn(Optional.of(parent));
        given(biosRepository.existsByBoardModel_IdAndVersionAndIsDeletedFalse(2L, bios.getVersion()))
                .willReturn(false);

        biosLifecycleService.restore(5L);

        verify(trashLifecycleService).restoreFromTrash(any(), any());
    }

    // ==== purge ========================================================

    @Test
    @DisplayName("purge(happy) : soft-deleted BIOS 영구 삭제 + 트리 정리")
    void purge_whenSoftDeleted_deletesEntity() {
        BoardModel parent = parent(2L, true, false, false);
        BoardBIOS softDeleted = bios(5L, parent, true, false, true);
        given(biosRepository.findById(5L)).willReturn(Optional.of(softDeleted));
        // E2-1-a — 삭제 후 남은 행(순위 2 · 3)이 밀집 1..2 로 재번호되는지까지 검증.
        BoardBIOS remainA = bios(6L, parent, true, false, false);
        remainA.assignVersionRank(2);
        BoardBIOS remainB = bios(7L, parent, true, false, false);
        remainB.assignVersionRank(3);
        given(biosRepository.findAllByBoardModel_IdOrderByVersionRankAsc(2L))
                .willReturn(java.util.List.of(remainA, remainB));

        biosLifecycleService.purge(5L);

        verify(bundleTreeCleanupService).purgeOwnedTree(softDeleted, "purgeBios");   // HF31 — 소유 확인은 정리 서비스가
        verify(biosRepository).delete(softDeleted);
        org.assertj.core.api.Assertions.assertThat(remainA.getVersionRank()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(remainB.getVersionRank()).isEqualTo(2);
    }

    @Test
    @DisplayName("purge(fail) : BIOS 세팅 템플릿이 쓰는 BIOS 는 가드의 사유로 거절하고 트리와 행을 지우지 않는다")
    void purge_whenReferencedByTemplate_throws() {
        BoardModel parent = parent(2L, true, false, false);
        BoardBIOS softDeleted = bios(5L, parent, true, false, true);
        given(biosRepository.findById(5L)).willReturn(Optional.of(softDeleted));
        String reason = "이 BIOS 펌웨어를 참조하는 다음 항목이 남아 있어 영구 삭제할 수 없습니다: BIOS 세팅 템플릿 2 개.";
        org.mockito.BDDMockito.willThrow(new IllegalBiosStateException(reason)).given(purgeGuard).assertPurgeable(5L);

        assertThatThrownBy(() -> biosLifecycleService.purge(5L))
                .isInstanceOf(IllegalBiosStateException.class)
                .hasMessage(reason);
        org.mockito.Mockito.verifyNoInteractions(bundleTreeCleanupService);
        verify(biosRepository, org.mockito.Mockito.never()).delete(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("purge(fail) : 활성 BIOS 에 purge → IllegalBiosStateException")
    void purge_whenActive_throws() {
        BoardModel parent = parent(2L, true, false, false);
        BoardBIOS active = bios(5L, parent, true, false, false);
        given(biosRepository.findById(5L)).willReturn(Optional.of(active));

        assertThatThrownBy(() -> biosLifecycleService.purge(5L))
                .isInstanceOf(IllegalBiosStateException.class);
        verify(biosRepository, never()).delete(any());
    }

    // ==== fixtures =====================================================

    private static BoardModel parent(Long id, boolean enabled, boolean deprecated, boolean deleted) {
        BoardModel p = BoardModel.builder()
                .id(id).vendor(Vendor.GIGABYTE).modelName("P13R-E")
                .ownEnabled(enabled).ownDeprecated(deprecated).isDeleted(deleted)
                .build();
        p.recomputeEffective();
        return p;
    }

    private static BoardBIOS bios(Long id, BoardModel parent, boolean enabled, boolean deprecated, boolean deleted) {
        BoardBIOS b = BoardBIOS.builder()
                .id(id).boardModel(parent).name("BIOS-" + id).version("1." + id)
                .treeRootPath("/fw/bios/" + id).entrypointRelativePath("flash.nsh")
                .manifestHash("h").markerSignature("s")
                .fileCount(2).totalBytes(100L)
                .ownEnabled(enabled).ownDeprecated(deprecated).isDeleted(deleted)
                .build();
        b.recomputeEffective();
        return b;
    }
    // ==== 쓰이는 중인 펌웨어 ========================

    @Test
    @DisplayName("softDelete: 다른 작업이 쓰고 있는 펌웨어는 휴지통으로 옮기지 않고 그 사유로 409 다")
    void softDelete_inUse_rejected() {
        BoardModel parent = BoardModel.builder().id(1L).modelName("MS73-HB1").build();
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios(5L, parent, true, false, false)));
        given(firmwareUseProbe.inUseReason(5L)).willReturn(Optional.of("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> biosLifecycleService.softDelete(5L))
                .isInstanceOf(com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException.class)
                .hasMessage("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");

        verify(trashLifecycleService, never()).softDeleteToTrash(org.mockito.ArgumentMatchers.any());
    }

    // ==== 진행 중인 프로비저닝이 쓰는 자원 (HF74) ========================

    @Test
    @DisplayName("softDelete, softDeleteWithIntent(409) : 진행 중인 프로비저닝이 쓰는 자원은 옮기지 않는다. 화면의 사유와 같은 문장이고 다른 자원은 막지 않는다")
    void softDelete_whileRunning_rejected() {
        given(runningResources.current()).willReturn(new com.example.serverprovision.global.lifecycle.RunningResources(java.util.Set.of(new com.example.serverprovision.global.trash.ResourceKey(com.example.serverprovision.global.marker.ResourceType.BIOS_BUNDLE, 5L))));
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios(5L, parent(2L, true, false, false), true, false, false)));
        String reason = "이 펌웨어를 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";

        org.assertj.core.api.Assertions.assertThat(biosLifecycleService.softDeleteBlockReasons(java.util.List.of(5L, 6L)))
                .containsExactly(java.util.Map.entry(5L, reason));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> biosLifecycleService.softDelete(5L))
                .isInstanceOf(com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException.class).hasMessage(reason);
        for (com.example.serverprovision.global.lifecycle.DeleteAction action : com.example.serverprovision.global.lifecycle.DeleteAction.values()) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> biosLifecycleService.softDeleteWithIntent(5L, action))
                    .isInstanceOf(com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException.class);
        }
        verify(trashLifecycleService, never()).softDeleteToTrash(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verifyNoInteractions(softDeleteIntentService);
    }
}
