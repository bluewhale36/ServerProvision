package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import com.example.serverprovision.global.marker.ContentChangeProbe;
import com.example.serverprovision.global.marker.MarkerContent;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.marker.MarkerLayout;
import com.example.serverprovision.global.marker.exception.MarkerMissingException;
import com.example.serverprovision.global.marker.service.ProvisionMarkerService;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bmc.entity.BoardBMC;
import com.example.serverprovision.management.bmc.repository.BmcRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.FirmwareSelectionRequest;
import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;

/**
 * E2-1-b — 펌웨어 해석 진리표. 이 판정이 phase 진입 준비도 그 자체이므로(별도 검증 로직을 짓지
 * 않는다는 설계), 진리표의 각 행이 여기서 고정된다. 판정 순서도 함께 지킨다 — 선행 검사(보드 대조)
 * → 참조 실존 → lifecycle → 파일 존재 → 마커 부재 → 서명 검증.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FirmwareResolverTest {

    private static final Long BOARD_ID = 6L;

    @Mock BiosRepository biosRepository;
    @Mock BmcRepository bmcRepository;
    @Mock ProvisionMarkerService provisionMarkerService;
    @Mock ContentChangeProbe contentChangeProbe;

    private FirmwareResolver resolver;

    @TempDir Path tmp;
    private Path liveTree;

    @BeforeEach
    void setUp() throws IOException {
        resolver = new FirmwareResolver(biosRepository, bmcRepository, provisionMarkerService, contentChangeProbe);
        liveTree = Files.createDirectories(tmp.resolve("bundle"));
        Files.writeString(liveTree.resolve("f.nsh"), "flash");
        // 기본값 — 마커는 있고 서명도 유효하다. 각 시험이 필요한 것만 뒤집는다.
        given(provisionMarkerService.read(any(), any())).willReturn(marker());
        given(provisionMarkerService.verifySignature(any())).willReturn(true);
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of());   // BMC 축은 시험마다 필요할 때만 채운다
    }

    // ==== 선행 검사 — 보드는 두 축이 함께 쓰는 단일 필드 ====================

    @Test
    @DisplayName("선행 검사 : 정의서가 지정한 보드 ≠ 게스트 보드 → 축 평가 없이 두 축 BLOCKED")
    void boardMismatch_blocksBothAxesWithoutAxisEvaluation() {
        FirmwareResolution resolution = resolver.resolve(specifiedBoard(99L), BOARD_ID);

        assertThat(resolution.bios().reason()).isEqualTo(FirmwareAxisReason.BOARD_MISMATCH);
        assertThat(resolution.bmc().reason()).isEqualTo(FirmwareAxisReason.BOARD_MISMATCH);
        assertThat(resolution.grade()).isEqualTo(ReadinessGrade.BLOCKED);
        // 축 평가로 내려가지 않았다 — 카탈로그를 아예 묻지 않는다.
        org.mockito.Mockito.verifyNoInteractions(biosRepository);
    }

    @Test
    @DisplayName("선행 검사(U10) : 보드를 여럿 지정하면 서버 보드가 그 집합에 있을 때만 축을 평가한다")
    void multipleBoards_acceptsOnlyListedBoards() {
        BasicUpdateRequest twoBoards = new BasicUpdateRequest(BoardModelSelectionRequest.specified(BOARD_ID, 99L),
                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null), new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null));
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "F27", 1, true)));

        assertThat(resolver.resolve(twoBoards, BOARD_ID).bios().reason()).isNotEqualTo(FirmwareAxisReason.BOARD_MISMATCH);
        assertThat(resolver.resolve(twoBoards, 7L).bios().reason()).isEqualTo(FirmwareAxisReason.BOARD_MISMATCH);
    }

    @Test
    @DisplayName("선행 검사 : 보드 AUTO 는 게스트 보드를 그대로 쓴다(대조 대상 없음)")
    void autoBoard_usesGuestBoard() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "F27", 1, true)));

        FirmwareResolution resolution = resolver.resolve(autoBoard(), BOARD_ID);

        assertThat(resolution.bios().isSelected()).isTrue();
        assertThat(resolution.bios().display()).isEqualTo("F27");
    }

    // ==== LATEST — 순서 SSOT 소비(E2-1-a) ================================

    @Test
    @DisplayName("LATEST : 순위 1위 활성 후보를 고른다 — 화면의 latest 표시와 같은 술어")
    void latest_picksRankOneEnabled() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "A40", 1, true), bios(2L, "2101", 2, true)));

        AxisResolution bios = resolver.resolve(autoBoard(), BOARD_ID).bios();

        // 문자열로 비교했다면 결과가 뒤집혔을 조합이다 — 순서는 운영자가 정한 값에서만 온다.
        assertThat(bios.display()).isEqualTo("A40");
        assertThat(bios.firmwareId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("latestPicksOf(HF74) : 최신을 고른 쪽의 펌웨어를 파일과 표지를 읽지 않고 답한다. 후보가 없는 쪽과 지정한 쪽은 빠진다")
    void latestPicks_doNotReadFiles() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "A40", 1, true), bios(2L, "2101", 2, true)));
        org.mockito.Mockito.clearInvocations(provisionMarkerService);

        assertThat(resolver.latestPicksOf(autoBoard(), BOARD_ID)).containsExactly(
                new com.example.serverprovision.global.trash.ResourceKey(com.example.serverprovision.global.marker.ResourceType.BIOS_BUNDLE, 1L));
        org.mockito.Mockito.verifyNoInteractions(contentChangeProbe);
        org.mockito.Mockito.verify(provisionMarkerService, org.mockito.Mockito.never()).read(any(), any());
    }

    @Test
    @DisplayName("LATEST : 1위가 비활성이면 다음 활성 후보로 — 운영자가 내려 둔 자원은 건너뛴다")
    void latest_skipsDisabledTop() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "A40", 1, false), bios(2L, "2101", 2, true)));

        assertThat(resolver.resolve(autoBoard(), BOARD_ID).bios().display()).isEqualTo("2101");
    }

    @Test
    @DisplayName("LATEST : 쓸 수 있는 후보 0 → SKIPPED(NO_CANDIDATE) — 등록 0 과 전부 비활성을 함께 덮는다")
    void latest_noEnabledCandidate_skips() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "A40", 1, false)));

        AxisResolution bios = resolver.resolve(autoBoard(), BOARD_ID).bios();

        assertThat(bios.reason()).isEqualTo(FirmwareAxisReason.NO_CANDIDATE);
        assertThat(bios.outcome()).isEqualTo(AxisResolution.AxisOutcome.SKIPPED);
    }

    // ==== 승인 — BIOS 는 승인된 펌웨어만 굽기 목표다 ======================

    @Test
    @DisplayName("LATEST : 새로 등록한 미검증 펌웨어가 1 위여도 건너뛰고 승인된 다음 순위를 고른다")
    void latest_skipsUnverifiedTop() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(unverifiedBios(1L, "F32", 1), bios(2L, "F31", 2, true)));

        AxisResolution bios = resolver.resolve(autoBoard(), BOARD_ID).bios();

        assertThat(bios.isSelected()).isTrue();
        assertThat(bios.display()).isEqualTo("F31");
        assertThat(bios.firmwareId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("LATEST : 승인된 펌웨어가 없으면 SKIPPED(NO_CANDIDATE)다. 막지 않고 건너뛴다")
    void latest_noApprovedCandidate_skips() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(unverifiedBios(1L, "R25", 1), unverifiedBios(2L, "R24", 2)));

        AxisResolution bios = resolver.resolve(autoBoard(), BOARD_ID).bios();

        assertThat(bios.reason()).isEqualTo(FirmwareAxisReason.NO_CANDIDATE);
        assertThat(bios.outcome()).isEqualTo(AxisResolution.AxisOutcome.SKIPPED);
    }

    @Test
    @DisplayName("SPECIFIED : 지정한 펌웨어가 미검증(승인 취소 포함)이면 BLOCKED(NOT_APPROVED)다. 건너뛰지 않고 기다리며 개시는 막지 않는다. 파일과 마커는 보지 않는다")
    void specified_unapproved_waits() {
        given(biosRepository.findByIdAndBoardModel_Id(7L, BOARD_ID)).willReturn(Optional.of(unverifiedBios(7L, "F29", 1)));

        AxisResolution bios = resolver.resolve(specifiedBios(7L), BOARD_ID).bios();

        assertThat(bios.reason()).isEqualTo(FirmwareAxisReason.NOT_APPROVED);
        assertThat(bios.outcome()).isEqualTo(AxisResolution.AxisOutcome.BLOCKED);
        assertThat(bios.message("BIOS")).contains("정의서가 지정한 펌웨어가 승인되지 않아 쓸 수 없습니다");
        assertThat(bios.startBlock("BIOS")).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(provisionMarkerService);
    }

    @Test
    @DisplayName("BMC 는 승인을 보지 않는다: 종전대로 순위 1 위 활성 후보를 고른다")
    void bmc_ignoresApproval() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID)).willReturn(List.of());
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bmc(2L, "13.06.26")));

        assertThat(resolver.resolve(autoBoard(), BOARD_ID).bmc().isSelected()).isTrue();
    }

    // ==== SPECIFIED — 소프트참조라 부재가 정상 상태다 =====================

    @Test
    @DisplayName("SPECIFIED : 지정한 자원이 사라짐 → SKIPPED(REFERENCE_GONE)")
    void specified_gone_skips() {
        given(biosRepository.findByIdAndBoardModel_Id(7L, BOARD_ID)).willReturn(Optional.empty());

        assertThat(resolver.resolve(specifiedBios(7L), BOARD_ID).bios().reason())
                .isEqualTo(FirmwareAxisReason.REFERENCE_GONE);
    }

    @Test
    @DisplayName("SPECIFIED : 지정한 자원이 비활성 → SKIPPED(DISABLED)")
    void specified_disabled_skips() {
        given(biosRepository.findByIdAndBoardModel_Id(7L, BOARD_ID))
                .willReturn(Optional.of(bios(7L, "F27", 1, false)));

        assertThat(resolver.resolve(specifiedBios(7L), BOARD_ID).bios().reason())
                .isEqualTo(FirmwareAxisReason.DISABLED);
    }

    // ==== 파일 · 무결성 =================================================

    @Test
    @DisplayName("파일 트리 · 진입점 부재 → SKIPPED(FILE_MISSING)")
    void fileMissing_skips() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(biosAt(1L, "F27", tmp.resolve("사라진-경로").toString())));

        assertThat(resolver.resolve(autoBoard(), BOARD_ID).bios().reason())
                .isEqualTo(FirmwareAxisReason.FILE_MISSING);
    }

    @Test
    @DisplayName("마커 부재 → BLOCKED(MARKER_MISSING) — 계보를 확인할 수 없는 재료로는 시작하지 않는다")
    void markerMissing_blocks() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "F27", 1, true)));
        willThrow(new MarkerMissingException(liveTree.toString()))
                .given(provisionMarkerService).read(any(), any());

        FirmwareResolution resolution = resolver.resolve(autoBoard(), BOARD_ID);

        assertThat(resolution.bios().reason()).isEqualTo(FirmwareAxisReason.MARKER_MISSING);
        assertThat(resolution.grade()).isEqualTo(ReadinessGrade.BLOCKED);
    }

    @Test
    @DisplayName("서명 검증 실패 → BLOCKED(SIGNATURE_INVALID)")
    void signatureInvalid_blocks() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "F27", 1, true)));
        given(provisionMarkerService.verifySignature(any())).willReturn(false);

        assertThat(resolver.resolve(autoBoard(), BOARD_ID).bios().reason())
                .isEqualTo(FirmwareAxisReason.SIGNATURE_INVALID);
    }

    @Test
    @DisplayName("내용 변경 표시가 닫히지 않은 펌웨어(HF67) → BIOS 와 BMC 모두 BLOCKED(CONTENT_CHANGED), 개시도 막는다")
    void contentChanged_blocksBothKinds() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "F27", 1, true)));
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bmc(3L, "13.06.27")));
        given(contentChangeProbe.isContentChanged(ResourceType.BIOS_BUNDLE, 1L)).willReturn(true);
        given(contentChangeProbe.isContentChanged(ResourceType.BMC_FIRMWARE, 3L)).willReturn(true);

        FirmwareResolution resolution = resolver.resolve(autoBoard(), BOARD_ID);

        assertThat(resolution.bios().reason()).isEqualTo(FirmwareAxisReason.CONTENT_CHANGED);
        assertThat(resolution.bmc().reason()).isEqualTo(FirmwareAxisReason.CONTENT_CHANGED);
        assertThat(resolution.grade()).isEqualTo(ReadinessGrade.BLOCKED);
        assertThat(resolution.startBlocks()).containsExactly(
                "BIOS 펌웨어 파일의 내용이 등록한 때와 달라 자원 무결성 점검에서 내용 변경을 해결해야 합니다.",
                "BMC 펌웨어 파일의 내용이 등록한 때와 달라 자원 무결성 점검에서 내용 변경을 해결해야 합니다.");
    }

    @Test
    @DisplayName("내용 변경 표시는 자원 종류와 번호가 같은 것만 본다. 표시가 없으면 고르고 개시도 막지 않는다")
    void contentChanged_onlyForThatResource() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "F27", 1, true)));
        given(contentChangeProbe.isContentChanged(ResourceType.BMC_FIRMWARE, 1L)).willReturn(true);   // 번호만 같은 다른 종류

        FirmwareResolution resolution = resolver.resolve(autoBoard(), BOARD_ID);

        assertThat(resolution.bios().isSelected()).isTrue();
        assertThat(resolution.startBlocks()).isEmpty();
    }

    @Test
    @DisplayName("내용 변경이 서명 불일치보다 먼저다. 개시를 막는 사유가 다른 무결성 사유에 가려지지 않는다")
    void contentChanged_precedesSignatureInvalid() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "F27", 1, true)));
        given(provisionMarkerService.verifySignature(any())).willReturn(false);
        given(contentChangeProbe.isContentChanged(ResourceType.BIOS_BUNDLE, 1L)).willReturn(true);

        FirmwareResolution resolution = resolver.resolve(autoBoard(), BOARD_ID);

        assertThat(resolution.bios().reason()).isEqualTo(FirmwareAxisReason.CONTENT_CHANGED);
        assertThat(resolution.startBlocks()).hasSize(1);   // 서명 불일치만 있으면 개시를 받지만, 표시가 함께 열려 있으면 막는다
    }

    @Test
    @DisplayName("무결성은 경량 — 트리 전량 해시(TAMPERED 판정)는 진입 판정에서 하지 않는다(굽기 직전 소관)")
    void integrityCheck_isLightweight() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "F27", 1, true)));

        resolver.resolve(autoBoard(), BOARD_ID);

        org.mockito.Mockito.verify(provisionMarkerService).read(liveTree, MarkerLayout.IN_TREE);
        org.mockito.Mockito.verify(provisionMarkerService).verifySignature(any());
        org.mockito.Mockito.verifyNoMoreInteractions(provisionMarkerService);
    }

    // ==== 등급 종합 =====================================================

    @Test
    @DisplayName("등급 : 두 축 선택 → READY / 한 축 건너뜀 → DEGRADED / 한 축 차단 → BLOCKED")
    void grade_combinesAxes() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bios(1L, "F27", 1, true)));
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of(bmc(2L, "13.06.26")));
        assertThat(resolver.resolve(autoBoard(), BOARD_ID).grade()).isEqualTo(ReadinessGrade.READY);

        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD_ID))
                .willReturn(List.of());   // BMC 후보 없음 — 그 축만 건너뛴다
        FirmwareResolution degraded = resolver.resolve(autoBoard(), BOARD_ID);
        assertThat(degraded.grade()).isEqualTo(ReadinessGrade.DEGRADED);
        assertThat(degraded.notes()).hasSize(1);
        assertThat(degraded.wireSummary()).isEqualTo("BIOS=F27 BMC=NO_CANDIDATE");

        given(provisionMarkerService.verifySignature(any())).willReturn(false);
        assertThat(resolver.resolve(autoBoard(), BOARD_ID).grade()).isEqualTo(ReadinessGrade.BLOCKED);
    }

    // ==== fixture =======================================================

    private BasicUpdateRequest autoBoard() {
        return new BasicUpdateRequest(
                new BoardModelSelectionRequest(BoardModelSelectionMode.AUTO, null),
                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null),
                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null));
    }

    private BasicUpdateRequest specifiedBoard(Long boardModelId) {
        return new BasicUpdateRequest(
                BoardModelSelectionRequest.specified(boardModelId),
                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null),
                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null));
    }

    private BasicUpdateRequest specifiedBios(Long firmwareId) {
        return new BasicUpdateRequest(
                BoardModelSelectionRequest.specified(BOARD_ID),
                new FirmwareSelectionRequest(FirmwareSelectionMode.SPECIFIED, firmwareId),
                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null));
    }

    private BoardBIOS bios(long id, String version, int rank, boolean enabled) {
        return biosBuilder(id, version, rank, enabled, liveTree.toString());
    }

    private BoardBIOS biosAt(long id, String version, String treeRoot) {
        return biosBuilder(id, version, 1, true, treeRoot);
    }

    /** 기본은 승인된 펌웨어다. 굽기 목표는 승인된 것만이라, 미검증 시나리오는 {@link #unverifiedBios} 로 따로 만든다. */
    private BoardBIOS biosBuilder(long id, String version, int rank, boolean enabled, String treeRoot) {
        BoardBIOS bios = unapprovedBuilder(id, version, rank, enabled, treeRoot);
        bios.approve("root", java.time.LocalDateTime.of(2026, 11, 30, 10, 0));
        return bios;
    }

    private BoardBIOS unverifiedBios(long id, String version, int rank) {
        return unapprovedBuilder(id, version, rank, true, liveTree.toString());
    }

    private BoardBIOS unapprovedBuilder(long id, String version, int rank, boolean enabled, String treeRoot) {
        return BoardBIOS.builder()
                .id(id).boardModel(board()).name("bios" + id).version(version)
                .treeRootPath(treeRoot).entrypointRelativePath("f.nsh")
                .manifestHash("h").markerSignature("s").fileCount(1).totalBytes(10L)
                .versionRank(rank).isEnabled(enabled).isDeleted(false).build();
    }

    private BoardBMC bmc(long id, String version) {
        return BoardBMC.builder()
                .id(id).boardModel(board()).name("bmc" + id).version(version)
                .treeRootPath(liveTree.toString()).legacyFilePath(liveTree.toString())
                .boardModelIdMirror(BOARD_ID).entrypointRelativePath("f.nsh")
                .manifestHash("h").fileCount(1).totalBytes(10L)
                .versionRank(1).isEnabled(true).isDeleted(false).build();
    }

    private BoardModel board() {
        return BoardModel.builder().id(BOARD_ID).vendor(Vendor.GIGABYTE).modelName("MS73-HB1")
                .isEnabled(true).isDeleted(false).build();
    }

    private MarkerContent marker() {
        return new MarkerContent("BIOS_BUNDLE", 1L, Map.of(), Instant.now(), "h", "sig");
    }
    // ==== 승인 여부를 보지 않는 해석 (BIOS 자료 수집) ====================

    @Test
    @DisplayName("승인 여부를 보지 않는 해석: 미검증 펌웨어도 파일과 표식이 정상이면 고르고 이미지 경로를 싣는다")
    void ignoringApproval_selectsAnUnverifiedFirmware() {
        BoardBIOS unverified = unapprovedBuilder(7L, "F47", 1, true, liveTree.toString());
        given(biosRepository.findByIdAndBoardModel_Id(7L, BOARD_ID)).willReturn(Optional.of(unverified));

        AxisResolution collected = resolver.resolveBiosIgnoringApproval(7L, BOARD_ID);

        assertThat(collected.isSelected()).isTrue();
        assertThat(collected.firmwareId()).isEqualTo(7L);
        assertThat(collected.display()).isEqualTo("F47");
        assertThat(collected.imagePath()).startsWith(liveTree.toString());
    }

    @Test
    @DisplayName("승인 여부를 보지 않는 해석: 파일이 없거나 표식이 틀리면 프로비저닝의 해석과 같은 사유를 낸다")
    void ignoringApproval_keepsTheFileChecks() {
        BoardBIOS missing = unapprovedBuilder(8L, "F48", 1, true, tmp.resolve("gone").toString());
        given(biosRepository.findByIdAndBoardModel_Id(8L, BOARD_ID)).willReturn(Optional.of(missing));
        assertThat(resolver.resolveBiosIgnoringApproval(8L, BOARD_ID).reason()).isEqualTo(FirmwareAxisReason.FILE_MISSING);

        BoardBIOS tampered = unapprovedBuilder(9L, "F49", 1, true, liveTree.toString());
        given(biosRepository.findByIdAndBoardModel_Id(9L, BOARD_ID)).willReturn(Optional.of(tampered));
        given(provisionMarkerService.verifySignature(any())).willReturn(false);
        assertThat(resolver.resolveBiosIgnoringApproval(9L, BOARD_ID).reason())
                .isEqualTo(FirmwareAxisReason.SIGNATURE_INVALID);

        given(biosRepository.findByIdAndBoardModel_Id(10L, BOARD_ID)).willReturn(Optional.empty());
        assertThat(resolver.resolveBiosIgnoringApproval(10L, BOARD_ID).reason())
                .isEqualTo(FirmwareAxisReason.REFERENCE_GONE);

        // HF67 — BIOS 자료 수집의 굽기도 내용 변경 표시가 열린 펌웨어는 굽지 않는다.
        given(provisionMarkerService.verifySignature(any())).willReturn(true);
        given(contentChangeProbe.isContentChanged(ResourceType.BIOS_BUNDLE, 9L)).willReturn(true);
        assertThat(resolver.resolveBiosIgnoringApproval(9L, BOARD_ID).reason())
                .isEqualTo(FirmwareAxisReason.CONTENT_CHANGED);
    }

}
