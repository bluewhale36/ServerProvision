package com.example.serverprovision.provisioning.biossetting.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;

import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;

import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialUploadFormResponse;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.dto.response.BoardBiosMaterialsResponse;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialSummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** S23-2-1 CP7 — 메인보드 목록 셋째 칸의 BIOS 자료 표. 보드마다 한 벌, 휴지통 보드는 빠지고, 권한 사유는 모든 표에 같다. */
class BiosMaterialQueryServiceTest {

    private final BoardModelRepository boardModelRepository = mock(BoardModelRepository.class);
    private final BiosRegistrySnapshotRepository registryRepository = mock(BiosRegistrySnapshotRepository.class);
    private final BiosSetupDataSnapshotRepository setupDataRepository = mock(BiosSetupDataSnapshotRepository.class);
    private final BiosRegistryResolver resolver = mock(BiosRegistryResolver.class);
    private final BiosMaterialQueryService service =
            new BiosMaterialQueryService(boardModelRepository, registryRepository, setupDataRepository, resolver);

    private final BoardModel active = BoardModel.builder().id(1L).vendor(Vendor.GIGABYTE).modelName("MS73-HB1")
            .isEnabled(true).isDeleted(false).build();
    private final BoardModel trashed = BoardModel.builder().id(2L).vendor(Vendor.GIGABYTE).modelName("MD72-HB3")
            .isEnabled(false).isDeleted(true).build();

    @BeforeEach
    void setUp() {
        given(boardModelRepository.findAllById(List.of(1L, 2L))).willReturn(List.of(active, trashed));
        given(resolver.orderedVersions(active)).willReturn(List.of(BiosVersion.of("F44"), BiosVersion.of("F29")));
        given(resolver.bundleVersions(active)).willReturn(List.of(BiosVersion.of("F44")));
        given(resolver.topBundleVersion(active)).willReturn(Optional.of(BiosVersion.of("F44")));
        BiosMaterialSummary uploaded = summary(7L, "F44");
        given(registryRepository.findByBoardModel_IdOrderByCapturedAtDesc(1L)).willReturn(List.of(uploaded));
        given(setupDataRepository.findByBoardModel_IdOrderByCapturedAtDesc(1L)).willReturn(List.of());
    }

    private static BiosMaterialSummary summary(Long id, String version) {
        BiosMaterialSummary row = mock(BiosMaterialSummary.class);
        given(row.getId()).willReturn(id);
        given(row.getBiosVersion()).willReturn(BiosVersion.of(version));
        given(row.getOrigin()).willReturn(BiosMaterialOrigin.UPLOADED);
        given(row.getCapturedAt()).willReturn(LocalDateTime.of(2026, 11, 21, 10, 5));
        given(row.getUploadedBy()).willReturn("ops");
        return row;
    }

    @Test
    @DisplayName("관리자: 활성 보드 한 벌만(휴지통 보드 제외), 행은 해석 순서, 목표 표지 · 업로드본 칸 · 올리기 가능")
    void admin_activeBoardOnly() {
        Map<Long, BoardBiosMaterialsResponse> tables = service.forBoards(List.of(1L, 2L), Set.of(Role.ADMIN, Role.USER));

        assertThat(tables).containsOnlyKeys(1L);
        BoardBiosMaterialsResponse table = tables.get(1L);
        assertThat(table.canManage()).isTrue();
        assertThat(table.rows()).extracting(BoardBiosMaterialsResponse.Row::biosVersion).containsExactly("F44", "F29");
        assertThat(table.rows().get(0).top()).isTrue();
        assertThat(table.rows().get(0).registry().source()).isEqualTo("ops");
        assertThat(table.rows().get(0).registry().sourceIsAddress()).isFalse();
        assertThat(table.rows().get(0).setupData()).isNull();
        assertThat(table.deleteBlockNote()).isNull();
    }

    @Test
    @DisplayName("일반 사용자: 표는 그대로 그리고 올리기 · 삭제 사유를 싣는다")
    void user_blockedReason() {
        BoardBiosMaterialsResponse table = service.forBoards(List.of(1L, 2L), Set.of(Role.USER)).get(1L);

        assertThat(table.canManage()).isFalse();
        assertThat(table.manageBlockReason()).isEqualTo("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.");
    }

    @Test
    @DisplayName("추가 화면: 대상 보드 표시와 버전 제안 · 일반 사용자는 403 · 휴지통 보드는 404")
    void uploadForm() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(active));
        given(boardModelRepository.findByIdAndIsDeletedFalse(2L)).willReturn(Optional.empty());

        BiosMaterialUploadFormResponse form = service.uploadForm(1L, Set.of(Role.ADMIN));
        assertThat(form.boardLabel()).isEqualTo("Gigabyte MS73-HB1");
        assertThat(form.bundleVersions()).containsExactly("F44");

        assertThatThrownBy(() -> service.uploadForm(1L, Set.of(Role.USER))).isInstanceOf(BoardAccessDeniedException.class);
        assertThatThrownBy(() -> service.uploadForm(2L, Set.of(Role.ADMIN))).isInstanceOf(BoardModelNotFoundException.class);
    }
}
