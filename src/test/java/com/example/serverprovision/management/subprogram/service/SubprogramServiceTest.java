package com.example.serverprovision.management.subprogram.service;

import java.util.List;
import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import static org.mockito.Mockito.verify;

import static org.mockito.Mockito.times;

import static org.mockito.ArgumentMatchers.any;

import com.example.serverprovision.management.subprogram.exception.InvalidSubprogramVariantException;

import com.example.serverprovision.management.subprogram.enums.InstallEntrypointKind;

import com.example.serverprovision.management.subprogram.entity.SubprogramVariant;

import com.example.serverprovision.management.subprogram.dto.request.SubprogramVariantRequest;

import com.example.serverprovision.management.os.enums.OSName;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.management.subprogram.dto.request.SubprogramUpdateRequest;
import com.example.serverprovision.management.subprogram.dto.response.SubprogramResponse;
import com.example.serverprovision.management.subprogram.entity.Subprogram;
import com.example.serverprovision.management.subprogram.enums.SubprogramKind;
import com.example.serverprovision.management.subprogram.exception.IllegalSubprogramStateException;
import com.example.serverprovision.management.subprogram.exception.SubprogramNotFoundException;
import com.example.serverprovision.management.subprogram.repository.SubprogramRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * R6-3 CP4 — 잔류 {@link SubprogramService} (read + update 코어) 단위 테스트.
 *
 * <p>fat service 5분할로 lifecycle 은 {@link SubprogramLifecycleServiceTest}, 등록은
 * {@link SubprogramRegistrationServiceTest}, 무결성은 {@link SubprogramIntegrityServiceTest} 로 이동했다.
 * 본 file 에는 조회 (findSubprogram) + 편집 (update) 시나리오만 잔류한다.</p>
 */
@ExtendWith(MockitoExtension.class)
class SubprogramServiceTest {

    @Mock SubprogramRepository subprogramRepository;
    @Mock BoardModelRepository boardModelRepository;
    @Mock com.example.serverprovision.global.security.EntrypointPolicyService entrypointPolicyService;
    @Mock com.example.serverprovision.management.os.repository.OSMetadataRepository osMetadataRepository;
    @InjectMocks SubprogramService subprogramService;

    @org.junit.jupiter.api.BeforeEach
    void stubSecurity() {
        // S3 — 테스트 의도와 무관한 가드는 통과시키는 default stub.
        org.mockito.Mockito.lenient().when(entrypointPolicyService.validateAndNormalize(
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(inv -> inv.getArgument(1));
    }

    private BoardModel activeBoard() {
        return BoardModel.builder()
                .id(10L).vendor(Vendor.GIGABYTE).modelName("MS03-CE0")
                .isEnabled(true).isDeleted(false).build();
    }

    /* ─────────────────────────── 조회 ─────────────────────────── */

    @Test
    @DisplayName("HF30-3 findSelection : 메인보드 자원 → 종류와 메인보드 id 키(휴지통 행도 찾는다)")
    void findSelection_boardScope() {
        Subprogram sp = Subprogram.builder()
                .id(5L).kind(SubprogramKind.DRIVER).boardModel(activeBoard())
                .name("n").version("v").treeRootPath("/p").manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(true).build();
        given(subprogramRepository.findById(5L)).willReturn(Optional.of(sp));

        var selection = subprogramService.findSelection(5L).orElseThrow();

        assertThat(selection.kind()).isEqualTo(SubprogramKind.DRIVER);
        assertThat(selection.scopeKey()).isEqualTo("10");
    }

    @Test
    @DisplayName("HF30-3 findSelection : 공용 자원 → 'common' 키 / 없는 id → 빈 값")
    void findSelection_commonAndMissing() {
        Subprogram sp = Subprogram.builder()
                .id(6L).kind(SubprogramKind.UTILITY).boardModel(null)
                .name("u").version("1").treeRootPath("/q").manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(false).build();
        given(subprogramRepository.findById(6L)).willReturn(Optional.of(sp));
        given(subprogramRepository.findById(99L)).willReturn(Optional.empty());

        assertThat(subprogramService.findSelection(6L).orElseThrow().scopeKey()).isEqualTo("common");
        assertThat(subprogramService.findSelection(6L).orElseThrow().kind()).isEqualTo(SubprogramKind.UTILITY);
        assertThat(subprogramService.findSelection(99L)).isEmpty();
    }


    @Test
    @DisplayName("findSubprogram(happy) : live 자원 → SubprogramResponse 반환")
    void findSubprogram_happy() {
        Subprogram sp = Subprogram.builder()
                .id(5L).kind(SubprogramKind.DRIVER).boardModel(activeBoard())
                .name("n").version("v").treeRootPath("/p").manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(false).build();
        given(subprogramRepository.findById(5L)).willReturn(Optional.of(sp));

        SubprogramResponse resp = subprogramService.findSubprogram(5L);

        assertThat(resp.id()).isEqualTo(5L);
        assertThat(resp.name()).isEqualTo("n");
    }

    @Test
    @DisplayName("findSubprogram(fail) : 자원 부재 → SubprogramNotFoundException")
    void findSubprogram_notFound() {
        given(subprogramRepository.findById(99L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> subprogramService.findSubprogram(99L))
                .isInstanceOf(SubprogramNotFoundException.class);
    }

    @Test
    @DisplayName("findSubprogram(fail) : soft-deleted 자원 → IllegalSubprogramStateException")
    void findSubprogram_softDeleted() {
        Subprogram sp = Subprogram.builder()
                .id(5L).kind(SubprogramKind.DRIVER).boardModel(activeBoard())
                .name("n").version("v").treeRootPath("/p").manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(true).build();
        given(subprogramRepository.findById(5L)).willReturn(Optional.of(sp));
        assertThatThrownBy(() -> subprogramService.findSubprogram(5L))
                .isInstanceOf(IllegalSubprogramStateException.class);
    }

    /* ─────────────────────────── 편집 ─────────────────────────── */

    @Test
    @DisplayName("update(happy · R15-1) : OS 와 변형 표를 교체한다 — 행마다 진입점 보안 검증 · 제출 순서로 sortOrder · 빈 버전은 null")
    void update_replacesVariants() {
        Subprogram sp = Subprogram.builder()
                .id(5L).kind(SubprogramKind.DRIVER).boardModel(activeBoard())
                .name("n").version("v").treeRootPath("/p").manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(false).build();
        sp.syncVariants(java.util.List.of(new SubprogramVariant(sp, "2016", "WIN2016/astgrp.inf", null, false, 0)));
        given(subprogramRepository.findById(5L)).willReturn(Optional.of(sp));

        subprogramService.update(5L, new SubprogramUpdateRequest("n", "v", "desc", OSName.WINDOWS_SERVER, java.util.List.of(
                new SubprogramVariantRequest("2025", "WDDM Installer/Win2025.msi", "/norestart", true),
                new SubprogramVariantRequest("  ", "WIN2022/astgrp.inf", null, false))));

        assertThat(sp.getOsName()).isEqualTo(OSName.WINDOWS_SERVER);
        assertThat(sp.getVariants()).hasSize(2);
        assertThat(sp.getVariants().get(0).getOsVersion()).isEqualTo("2025");
        assertThat(sp.getVariants().get(0).entrypointKind()).isEqualTo(InstallEntrypointKind.MSI);
        assertThat(sp.getVariants().get(0).isRebootRequired()).isTrue();
        assertThat(sp.getVariants().get(0).getSortOrder()).isZero();
        assertThat(sp.getVariants().get(1).getOsVersion()).isNull();          // 전 버전
        assertThat(sp.getVariants().get(1).getSortOrder()).isEqualTo(1);
        verify(entrypointPolicyService, times(2)).validateAndNormalize(any(), any());
    }

    @Test
    @DisplayName("update(fail · R15-1 · HF23) : 허용되지 않는 종류 · 같은 버전 + 같은 진입점 · 끝이 / 인데 폴더 없음 → InvalidSubprogramVariantException(필드 직결 400)")
    void update_variantRuleViolations() {
        Subprogram sp = Subprogram.builder()
                .id(7L).kind(SubprogramKind.DRIVER).boardModel(activeBoard())
                .name("n").version("v").treeRootPath("/p").manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(false).build();
        given(subprogramRepository.findById(7L)).willReturn(Optional.of(sp));

        assertThatThrownBy(() -> subprogramService.update(7L, new SubprogramUpdateRequest("n", "v", "d", null, java.util.List.of(
                new SubprogramVariantRequest("2025", "readme.txt", null, false)))))
                .isInstanceOf(InvalidSubprogramVariantException.class)
                .satisfies(e -> assertThat(((InvalidSubprogramVariantException) e).fieldName()).isEqualTo("variants[0].entrypointRelativePath"));

        assertThatThrownBy(() -> subprogramService.update(7L, new SubprogramUpdateRequest("n", "v", "d", null, java.util.List.of(
                new SubprogramVariantRequest("2025", "a/x.msi", null, false),
                new SubprogramVariantRequest("2025 ", "A\\X.MSI", null, false)))))
                .isInstanceOf(InvalidSubprogramVariantException.class)
                .satisfies(e -> assertThat(((InvalidSubprogramVariantException) e).fieldName()).isEqualTo("variants[1].entrypointRelativePath"));

        assertThatThrownBy(() -> subprogramService.update(7L, new SubprogramUpdateRequest("n", "v", "d", null, java.util.List.of(
                new SubprogramVariantRequest("2025", "no/such/folder/", null, false)))))
                .isInstanceOf(InvalidSubprogramVariantException.class)
                .satisfies(e -> assertThat(e.getMessage()).contains("폴더가 없습니다"));

        assertThat(sp.getVariants()).isEmpty();   // 어느 위반도 표를 바꾸지 않았다
    }

    @Test
    @DisplayName("update(happy · HF23) : 트리 안 실제 폴더는 끝에 / 를 붙여 FOLDER 로 저장 · 한 버전에 여러 행 · 다시 저장해도 같은 행(id) 유지")
    void update_folderEntrypoints(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tree) throws Exception {
        java.nio.file.Files.createDirectories(tree.resolve("PRO1000/Winx64/WS2025"));
        java.nio.file.Files.createDirectories(tree.resolve("PROXGB/Winx64/WS2025"));
        Subprogram sp = Subprogram.builder()
                .id(7L).kind(SubprogramKind.DRIVER).boardModel(activeBoard())
                .name("n").version("v").treeRootPath(tree.toString()).manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(false).build();
        given(subprogramRepository.findById(7L)).willReturn(Optional.of(sp));

        java.util.List<SubprogramVariantRequest> rows = java.util.List.of(
                new SubprogramVariantRequest("2025", "PRO1000/Winx64/WS2025", null, false),
                new SubprogramVariantRequest("2025", "PROXGB\\Winx64\\WS2025\\", null, false));
        subprogramService.update(7L, new SubprogramUpdateRequest("n", "v", "d", null, rows));

        assertThat(sp.getVariants()).extracting(com.example.serverprovision.management.subprogram.entity.SubprogramVariant::getEntrypointRelativePath)
                .containsExactly("PRO1000/Winx64/WS2025/", "PROXGB/Winx64/WS2025/");
        assertThat(sp.getVariants()).allSatisfy(v -> assertThat(v.entrypointKind())
                .isEqualTo(com.example.serverprovision.management.subprogram.enums.InstallEntrypointKind.FOLDER));

        // 같은 표를 다시 저장 — 동기화 키(버전 + 진입점)가 같으니 기존 행을 제자리에서 갱신한다(UNIQUE 충돌 없음)
        java.util.List<Object> before = new java.util.ArrayList<>(sp.getVariants());
        subprogramService.update(7L, new SubprogramUpdateRequest("n", "v", "d", null, rows));
        assertThat(sp.getVariants()).hasSize(2);
        assertThat(sp.getVariants().get(0)).isSameAs(before.get(0));
        assertThat(sp.getVariants().get(1)).isSameAs(before.get(1));
    }

    @Test
    @DisplayName("update(happy · R15-1) : 변형 표를 비우면 변형 없음(트리 전체 현행)으로 돌아간다")
    void update_emptyVariantsClears() {
        Subprogram sp = Subprogram.builder()
                .id(8L).kind(SubprogramKind.DRIVER).boardModel(activeBoard())
                .name("n").version("v").treeRootPath("/p").manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(false).build();
        sp.syncVariants(java.util.List.of(new SubprogramVariant(sp, "2025", "x.msi", null, false, 0)));
        given(subprogramRepository.findById(8L)).willReturn(Optional.of(sp));

        subprogramService.update(8L, new SubprogramUpdateRequest("n", "v", "desc", OSName.WINDOWS_SERVER, null));

        assertThat(sp.getVariants()).isEmpty();
    }

    @Test
    @DisplayName("update(R15-1 · CP5 F-1) : 같은 버전 키의 행은 제자리 갱신(인스턴스 유지) · 빠진 키만 제거 · 새 키만 추가 — 무변경 저장도 성립")
    void update_syncKeepsExistingRows() {
        Subprogram sp = Subprogram.builder()
                .id(9L).kind(SubprogramKind.DRIVER).boardModel(activeBoard())
                .name("n").version("v").treeRootPath("/p").manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(false).build();
        SubprogramVariant kept = new SubprogramVariant(sp, "2025", "WDDM Installer/Win2025.msi", null, true, 0);
        SubprogramVariant dropped = new SubprogramVariant(sp, "2016", "WIN2016/astgrp.inf", null, false, 1);
        sp.syncVariants(java.util.List.of(kept, dropped));
        given(subprogramRepository.findById(9L)).willReturn(Optional.of(sp));

        // 무변경 저장 — 실기와 같은 조작(폼을 열고 그대로 저장)
        subprogramService.update(9L, new SubprogramUpdateRequest("n", "v", "d", OSName.WINDOWS_SERVER, java.util.List.of(
                new SubprogramVariantRequest("2025", "WDDM Installer/Win2025.msi", null, true),
                new SubprogramVariantRequest("2016", "WIN2016/astgrp.inf", null, false))));
        assertThat(sp.getVariants()).containsExactly(kept, dropped);   // 같은 인스턴스(= 같은 id) 유지

        // 2016 제거 · 2025 인자 변경 · 2022 추가
        subprogramService.update(9L, new SubprogramUpdateRequest("n", "v", "d", OSName.WINDOWS_SERVER, java.util.List.of(
                new SubprogramVariantRequest("2022", "WDDM Installer/Win2022.msi", null, false),
                new SubprogramVariantRequest(" 2025 ", "WDDM Installer/Win2025.msi", "/quiet", false))));
        assertThat(sp.getVariants()).hasSize(2);
        assertThat(sp.getVariants().get(0).getOsVersion()).isEqualTo("2022");
        assertThat(sp.getVariants().get(1)).isSameAs(kept);
        assertThat(kept.getArguments()).isEqualTo("/quiet");
        assertThat(kept.isRebootRequired()).isFalse();
        assertThat(kept.getSortOrder()).isEqualTo(1);
        assertThat(sp.getVariants()).doesNotContain(dropped);
    }

    @Test
    @DisplayName("checkVariants(R15-1 · CP5 F-2) : 경로 보안 위반(../)은 행 필드 오류(ENTRYPOINT_PATH · 정책 사유 동반)로 나온다 · update 도 같은 판정으로 거절")
    void checkVariants_pathViolationAsFieldFinding() {
        Subprogram sp = Subprogram.builder()
                .id(11L).kind(SubprogramKind.DRIVER).boardModel(activeBoard())
                .name("n").version("v").treeRootPath("/p").manifestHash("h")
                .fileCount(1).totalBytes(1L).isDeleted(false).build();
        given(subprogramRepository.findById(11L)).willReturn(Optional.of(sp));
        org.mockito.Mockito.doThrow(new com.example.serverprovision.global.security.exception.EntrypointInvalidException("상위 경로(..) 금지"))
                .when(entrypointPolicyService).validateAndNormalize(any(), org.mockito.ArgumentMatchers.eq("../x.msi"));

        java.util.List<SubprogramVariantRules.Finding> findings = subprogramService.checkVariants(11L, java.util.List.of(
                new SubprogramVariantRequest("2025", "ok.msi", null, false),
                new SubprogramVariantRequest("2022", "../x.msi", null, false)));

        assertThat(findings).hasSize(1);
        assertThat(findings.getFirst().field()).isEqualTo("variants[1].entrypointRelativePath");
        assertThat(findings.getFirst().violation()).isEqualTo(SubprogramVariantRules.Violation.ENTRYPOINT_PATH);
        assertThat(findings.getFirst().message()).contains("저장 디렉토리 안의 상대 경로").contains("상위 경로(..) 금지");

        assertThatThrownBy(() -> subprogramService.update(11L, new SubprogramUpdateRequest("n", "v", "d", null, java.util.List.of(
                new SubprogramVariantRequest("2022", "../x.msi", null, false)))))
                .isInstanceOf(InvalidSubprogramVariantException.class);
        assertThat(sp.getVariants()).isEmpty();
    }

    /* ─────────────────────────── S8-3 — 조회 조건 ─────────────────────────── */

    private Subprogram sp(long id, BoardModel board, String name) {
        return Subprogram.builder()
                .id(id).kind(SubprogramKind.DRIVER).boardModel(board)
                .name(name).version("1.0").treeRootPath("/p" + id).manifestHash("h")
                .fileCount(1).totalBytes(1L).isEnabled(true).isDeleted(false).build();
    }

    @Test
    @DisplayName("findAllGrouped(S8-3) : 평소에는 공용 행 · 빈 보드가 남고, 조건 중에는 맞는 항목이 있는 범위만 남는다")
    void findAllGrouped_emptyScopesHiddenOnlyWhenFiltered() {
        BoardModel board = activeBoard();   // MS03-CE0
        BoardModel empty = BoardModel.builder().id(20L).vendor(Vendor.GIGABYTE).modelName("P13R")
                .isEnabled(true).isDeleted(false).build();
        given(boardModelRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc()).willReturn(List.of(board, empty));
        given(subprogramRepository.findAllByKindAndIsDeletedFalse(SubprogramKind.DRIVER))
                .willReturn(List.of(sp(1L, board, "mlnx-ofed"), sp(2L, null, "ipmitool")));

        assertThat(subprogramService.findAllGrouped(SubprogramKind.DRIVER, ResourceListQuery.unfiltered(false))).hasSize(3);

        var filtered = subprogramService.findAllGrouped(SubprogramKind.DRIVER, new ResourceListQuery("mlnx", null, null, false));
        assertThat(filtered).hasSize(1);
        assertThat(filtered.get(0).boardId()).isEqualTo(10L);
    }

    @Test
    @DisplayName("findAllGrouped(S8-3) : 보드 모델명 · '공용' 도 검색 대상이다")
    void findAllGrouped_searchByScopeName() {
        BoardModel board = activeBoard();
        given(boardModelRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc()).willReturn(List.of(board));
        given(subprogramRepository.findAllByKindAndIsDeletedFalse(SubprogramKind.DRIVER))
                .willReturn(List.of(sp(1L, board, "mlnx-ofed"), sp(2L, null, "ipmitool")));

        var byBoard = subprogramService.findAllGrouped(SubprogramKind.DRIVER, new ResourceListQuery("ms03", null, null, false));
        assertThat(byBoard).extracting(r -> r.isCommonScope()).containsExactly(false);

        var byCommon = subprogramService.findAllGrouped(SubprogramKind.DRIVER, new ResourceListQuery("공용", null, null, false));
        assertThat(byCommon).extracting(r -> r.isCommonScope()).containsExactly(true);
    }
}
