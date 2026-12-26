package com.example.serverprovision.management.bios.controller;

import com.example.serverprovision.global.lifecycle.LifecycleStage;
import com.example.serverprovision.global.marker.IntegrityStatus;
import com.example.serverprovision.management.bios.dto.response.BiosFirmwareApprovalResponse;
import com.example.serverprovision.management.bios.dto.response.BiosResponse;
import com.example.serverprovision.management.bios.dto.response.BoardWithBiosListResponse;
import com.example.serverprovision.management.bios.service.BiosFirmwareFilePolicy;
import com.example.serverprovision.management.bios.service.BiosService;
import com.example.serverprovision.management.bios.service.approval.BiosFirmwareApprovalQueryService;
import com.example.serverprovision.management.board.dto.response.BoardModelResponse;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialsResponse;
import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BIOS 펌웨어 목록 셋째 칸의 '승인 상태' 필드와 BIOS 자료 필드, 등급에 따른 비활성의 렌더. 서비스는 대역이고
 * 컨트롤러와 템플릿, 조각은 실제로 지난다. 사유 문장이 서버의 403, 409 본문과 같은 문장임을 함께 고정한다.
 */
@WebMvcTest(controllers = BiosMetadataController.class)
class BiosFirmwareApprovalScreenFlowTest {

    private static final String LOCKED = "승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.";
    private static final String EDIT_DENIED = "BIOS 펌웨어는 관리자만 등록하거나 바꿀 수 있습니다.";
    private static final String MATERIAL_DENIED = "BIOS 자료는 관리자만 올리거나 지울 수 있습니다.";
    private static final String APPROVAL_DENIED = "승인은 최고 관리자만 할 수 있습니다.";
    private static final List<String> COVERAGE = List.of("메뉴 XML 에 놓인 속성 4100개", "편집 화면에 덧붙이는 속성 221개");

    @Autowired MockMvc mvc;
    @MockitoBean BiosService biosService;
    @MockitoBean BoardModelMetadataService boardModelService;
    @MockitoBean BiosFirmwareFilePolicy biosFirmwareFilePolicy;
    @MockitoBean BiosFirmwareApprovalQueryService approvalQueryService;
    @MockitoBean BiosMaterialQueryService materialQueryService;
    @MockitoBean com.example.serverprovision.management.bios.service.BiosLifecycleService biosLifecycleService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;
    @MockitoBean com.example.serverprovision.management.bios.spi.BiosFirmwareCollectionStatusProvider collectionStatusProvider;

    private static BiosResponse bios(long id, String version, boolean deleted) {
        return bios(id, version, deleted, false);
    }

    /** @param usable 굽기 목표가 될 수 있는 펌웨어인가(서비스가 {@code BoardBIOS.isUsable()} 로 채운다) */
    private static BiosResponse bios(long id, String version, boolean deleted, boolean usable) {
        return new BiosResponse(id, 10L, "BIOS " + version, version, "/fw/" + version, "f.nsh", "h", 1, 1L, null,
                IntegrityStatus.NOT_VERIFIED, true, deleted, false, false, false, false, usable, null);
    }

    private void board(Long latestId, BiosResponse... rows) {
        given(biosService.findAllGrouped(any())).willReturn(List.of(new BoardWithBiosListResponse(
                10L, Vendor.GIGABYTE, "Gigabyte", "MS04-CE0", false, latestId, Arrays.asList(rows))));
    }

    private static BiosMaterialsResponse.Cell cell(String kindPath, String badge, String source, String count, boolean deletable) {
        return new BiosMaterialsResponse.Cell(kindPath, badge, source, false, count, deletable);
    }

    /** 미검증 F32(올린 자료 두 가지)와 승인된 F31(넘긴 자료 두 가지, 잠김). */
    private void unverifiedAndApproved(String f32ActionBlock, String f32UploadBlock, boolean f32Deletable) {
        board(8L, bios(7L, "F32", false, false), bios(8L, "F31", false, true));
        given(approvalQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                7L, new BiosFirmwareApprovalResponse("미검증", false, null, null, f32ActionBlock),
                8L, new BiosFirmwareApprovalResponse("승인", true, "2026-11-30 14:00", "root",
                        f32ActionBlock == null ? null : APPROVAL_DENIED)));
        given(materialQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                7L, new BiosMaterialsResponse(7L,
                        cell("registry", "2026-11-30 업로드", "ops", "속성 4321개", f32Deletable),
                        cell("setup-data", "2026-11-30 업로드", "ops", "페이지 798개", f32Deletable),
                        f32UploadBlock, COVERAGE),
                8L, new BiosMaterialsResponse(8L,
                        cell("registry", "배포 이관", null, "속성 4321개", false),
                        cell("setup-data", "배포 이관", null, "페이지 798개", false),
                        f32UploadBlock == null ? LOCKED : f32UploadBlock, COVERAGE)));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("최고 관리자: 미검증 펌웨어에는 [승인], 승인된 펌웨어에는 [승인 취소] 와 바꾼 사람, 때가 보인다. 둘째 칸의 미검증 표지는 미검증 펌웨어에만 붙는다")
    void superAdmin_approvalField() throws Exception {
        unverifiedAndApproved(null, null, true);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<dt>승인 상태</dt>")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/approval/approve\"")))
                // 두 조작 모두 확인 창을 거친다. 폼이 표지와 창의 주소를 단다(S25-6)
                .andExpect(content().string(containsString("data-confirm-url=\"/management/bios/10/bios/7/approval/approve/confirm\"")))
                .andExpect(content().string(containsString("data-confirm-url=\"/management/bios/10/bios/8/approval/revoke/confirm\"")))
                .andExpect(content().string(containsString("/management/bios/bios-approval-confirm.js")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-outline-success\">승인</button>")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/8/approval/revoke\"")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-outline\">승인 취소</button>")))
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-green\">승인</span>")))
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-gray\">미검증</span>")))
                .andExpect(content().string(containsString("<div class=\"n-note\">2026-11-30 14:00 root</div>")))
                .andExpect(content().string(containsString("<span class=\"n-note\">미검증</span>")))
                // '미검증' 표지는 이름 라벨의 형제다. 이름이 말줄임에 잘려도 표지가 남는다(D-74)
                .andExpect(content().string(matchesPattern("(?s).*<span>F32</span>\\s*</span>\\s*<span class=\"n-note\">미검증</span>.*")))
                // 상세 칸은 기본 정보, 상태 정보, 기타 세 구획이고 승인 상태는 상태 정보의 첫 필드다
                .andExpect(content().string(matchesPattern("(?s).*<div class=\"n-section\">기본 정보</div>.*<div class=\"n-section\">상태 정보</div>\\s*"
                        + "<dl class=\"n-accordion-fields\">\\s*<div class=\"n-accordion-field\">\\s*<dt>승인 상태</dt>.*<dt>활성 상태</dt>.*"
                        + "<div class=\"n-section\">기타</div>.*<dt>저장 디렉토리</dt>.*")))
                .andExpect(content().string(not(containsString(APPROVAL_DENIED))))
                .andExpect(content().string(not(containsString(EDIT_DENIED))));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("읽을 수 없는 자료: 목록은 그대로 열리고 대조 줄에 그 사실이 보인다. 그 자료를 지우는 버튼과 다시 올리는 길이 남는다")
    void unreadableMaterials_listStillOpensWithTheWayBack() throws Exception {
        String unreadable = "BIOS 자료를 읽을 수 없습니다. 자료를 다시 올려야 합니다.";
        board(null, bios(7L, "F32", false, false));
        given(approvalQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                7L, new BiosFirmwareApprovalResponse("미검증", false, null, null, APPROVAL_DENIED)));
        given(materialQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                7L, new BiosMaterialsResponse(7L,
                        cell("registry", "2026-11-30 업로드", "ops", "속성 4321개", true),
                        cell("setup-data", "2026-11-30 업로드", "ops", "페이지 798개", true),
                        null, List.of(unreadable))));

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<dt>자료 대조</dt>")))
                .andExpect(content().string(matchesPattern("(?s).*<dd class=\"n-accordion-lines\">\\s*<span>" + unreadable + "</span>\\s*</dd>.*")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/materials/registry/delete\"")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/materials/setup-data/delete\"")))
                .andExpect(content().string(containsString("<a href=\"/management/bios/10/bios/7/materials/new\"")));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("순위 1 위인 미검증 펌웨어는 최신 후보가 아니다. 순위를 바꾼 화면이 '최신' 표시를 옮길 자리는 서버가 항목마다 그려 준다")
    void latestCandidateMark_followsServerPredicate() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, null, true);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesPattern("(?s).*data-os-id=\"7\"\\s+data-latest-candidate=\"false\".*")))
                .andExpect(content().string(matchesPattern("(?s).*data-os-id=\"8\"\\s+data-latest-candidate=\"true\".*")));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("BIOS 자료 필드: 출처와 올린 사람, 항목 수, 대조 한 줄이 보인다. 미검증 펌웨어의 자료만 지울 수 있고 승인된 펌웨어는 잠금 사유로 막힌다")
    void materialsFields() throws Exception {
        unverifiedAndApproved(null, null, true);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<dt>속성 JSON</dt>")))
                .andExpect(content().string(containsString("<dt>메뉴 XML</dt>")))
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-gray\">2026-11-30 업로드</span>")))
                .andExpect(content().string(containsString("<span>속성 4321개</span>")))
                .andExpect(content().string(containsString("<span>페이지 798개</span>")))
                .andExpect(content().string(containsString("<span class=\"n-note\">ops</span>")))
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-gray\">배포 이관</span>")))
                .andExpect(content().string(containsString("<dt>자료 대조</dt>")))
                // 자료 대조는 줄마다 한 span 이다. 쉼표로 이은 한 문장이 아니다
                .andExpect(content().string(matchesPattern("(?s).*<dd class=\"n-accordion-lines\">\\s*<span>" + COVERAGE.get(0)
                        + "</span>\\s*<span>" + COVERAGE.get(1) + "</span>\\s*</dd>.*")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/materials/registry/delete\"")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/materials/setup-data/delete\"")))
                .andExpect(content().string(containsString("data-confirm-material-delete data-resource-label=\"BIOS F32 메뉴 XML\"")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-danger\">삭제</button>")))
                .andExpect(content().string(not(containsString("/management/bios/10/bios/8/materials/registry/delete"))))
                .andExpect(content().string(containsString("<a href=\"/management/bios/10/bios/7/materials/new\"")))
                .andExpect(content().string(not(containsString("/management/bios/10/bios/8/materials/new"))))
                .andExpect(content().string(containsString("data-tooltip=\"" + LOCKED + "\"")))
                .andExpect(content().string(containsString("<button type=\"button\" class=\"n-btn n-btn-secondary\" disabled>자료 올리기</button>")))
                .andExpect(content().string(containsString("id=\"confirmMaterialDeleteModal\"")))
                .andExpect(content().string(containsString("/management/bios/bios-material-delete.js")));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("관리자 등급: 승인 버튼은 비활성이고 사유가 보인다. 승인 요청 폼은 그리지 않는다. 등록과 수정, 순위는 열려 있다")
    void admin_approvalBlocked() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, null, true);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"" + APPROVAL_DENIED + "\"")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-outline-success\" disabled>승인</button>")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-outline\" disabled>승인 취소</button>")))
                .andExpect(content().string(not(containsString("/approval/approve"))))
                .andExpect(content().string(not(containsString("/approval/revoke"))))
                .andExpect(content().string(containsString("data-rank-enabled=\"true\"")))
                .andExpect(content().string(containsString("href=\"/management/bios/new\"")))
                .andExpect(content().string(containsString("href=\"/management/bios/10/bios/7/edit\"")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/toggle\"")));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("사용자 등급: 등록, 수정, 삭제, 순위, 상태 전환이 비활성이고 그 사유는 화면 위 안내 판과 버튼의 말풍선이 말한다(터치 기기의 아래 글자는 끈다). 사유가 다른 자료 올리기는 버튼 곁에 둔다. 링크와 폼은 그리지 않고 무결성 검증만 남는다")
    void user_everythingBlocked() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, MATERIAL_DENIED, false);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<div class=\"n-alert n-alert-info n-alert-arrive\" role=\"status\">" + EDIT_DENIED + "</div>")))
                .andExpect(content().string(containsString("data-tooltip=\"" + EDIT_DENIED + "\" data-tooltip-touch=\"off\"")))
                .andExpect(content().string(containsString("<button type=\"button\" class=\"n-btn n-btn-primary\" disabled>+ BIOS 등록</button>")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-secondary n-btn-block\" disabled>+ BIOS 등록</button>")))
                .andExpect(content().string(containsString("data-rank-enabled=\"false\"")))
                .andExpect(content().string(containsString("n-rank-handle n-rank-handle-disabled")))
                .andExpect(content().string(containsString("aria-label=\"" + EDIT_DENIED + "\"")))
                .andExpect(content().string(not(containsString("id=\"fwRankHint\""))))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-secondary\" disabled>수정</button>")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-outline-danger\" disabled>삭제</button>")))
                .andExpect(content().string(containsString("disabled>비활성화</button>")))
                .andExpect(content().string(containsString("disabled>사용 중단 권고</button>")))
                .andExpect(content().string(containsString("data-tooltip=\"" + MATERIAL_DENIED + "\"")))
                .andExpect(content().string(not(containsString("href=\"/management/bios/new\""))))
                .andExpect(content().string(not(containsString("/management/bios/10/new"))))
                .andExpect(content().string(not(containsString("/bios/7/edit"))))
                .andExpect(content().string(not(containsString("action=\"/management/bios/10/bios/7/delete\""))))
                .andExpect(content().string(not(containsString("action=\"/management/bios/10/bios/7/toggle\""))))
                .andExpect(content().string(not(containsString("/materials/new"))))
                .andExpect(content().string(not(containsString("/materials/registry/delete"))))
                .andExpect(content().string(containsString("data-verify-url=\"/management/bios/10/bios/7/verify\"")));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("휴지통 펌웨어: 승인 상태는 보이고 자료 필드와 [자료 올리기] 는 그리지 않는다. 자료가 한 가지도 없으면 '미등록' 으로 쓴다")
    void trashedAndEmpty() throws Exception {
        board(null, bios(9L, "F29", true), bios(7L, "F32", false));
        given(approvalQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                9L, new BiosFirmwareApprovalResponse("승인", true, "2026-11-29 09:00", "root", null),
                7L, new BiosFirmwareApprovalResponse("미검증", false, null, null,
                        "속성 JSON 과 메뉴 XML 이 모두 있어야 승인할 수 있습니다.")));
        given(materialQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                7L, new BiosMaterialsResponse(7L, null, null, null, List.of())));

        mvc.perform(get("/management/bios?includeDeleted=true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/9/approval/revoke\"")))
                .andExpect(content().string(not(containsString("/management/bios/10/bios/9/materials"))))
                .andExpect(content().string(containsString("미등록")))
                .andExpect(content().string(not(containsString("<dt>자료 대조</dt>"))))
                .andExpect(content().string(containsString("data-tooltip=\"속성 JSON 과 메뉴 XML 이 모두 있어야 승인할 수 있습니다.\"")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/9/restore\"")))
                .andExpect(content().string(not(containsString("data-latest-mark"))));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("수정 화면: 승인된 펌웨어는 버전 칸이 읽기 전용이고 사유가 보인다. 미검증 펌웨어는 종전 안내가 보인다")
    void editForm_versionLock() throws Exception {
        given(boardModelService.findById(10L)).willReturn(new BoardModelResponse(
                10L, Vendor.GIGABYTE, "MS04-CE0", "", true, false, false, LifecycleStage.ACTIVE, null));
        given(biosService.findBios(10L, 8L)).willReturn(bios(8L, "F31", false));
        given(biosService.findBios(10L, 7L)).willReturn(bios(7L, "F32", false));
        given(approvalQueryService.versionLockReason(10L, 8L)).willReturn(Optional.of(LOCKED));
        given(approvalQueryService.versionLockReason(10L, 7L)).willReturn(Optional.empty());

        mvc.perform(get("/management/bios/10/bios/8/edit"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("readonly=\"readonly\"")))
                .andExpect(content().string(containsString("<div class=\"n-hint\">" + LOCKED + "</div>")))
                .andExpect(content().string(not(containsString("같은 메인보드 안에서 버전은 유일해야 합니다."))));

        mvc.perform(get("/management/bios/10/bios/7/edit"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("같은 메인보드 안에서 버전은 유일해야 합니다.")))
                .andExpect(content().string(not(containsString(LOCKED))));
    }

    // ---- S25-5-3: 펌웨어 칸의 BIOS 자료 수집 ----

    private static final String IN_USE = "이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
    private static final java.util.UUID COLLECTING_SERVER = java.util.UUID.fromString("11111111-2222-3333-4444-555555555555");

    private void collectionsAre(com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse f32) {
        given(collectionStatusProvider.statusOf(any())).willReturn(Map.of(
                7L, f32,
                8L, new com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse(null, null)));
    }

    private static com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse.Shown shown(
            String stage, boolean running, boolean succeeded, boolean failed, boolean needsReview, String note, String nextStep) {
        return new com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse.Shown(
                stage, running, succeeded, failed, needsReview, COLLECTING_SERVER, "srv-01",
                java.time.LocalDateTime.of(2026, 12, 8, 3, 0), note, nextStep);
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("관리자: 펌웨어 칸에 [BIOS 자료 수집] 이 있고 조각과 시작의 주소, 펌웨어 이름을 든다. 수집한 적이 없으면 필드는 '-' 이고 고르기 창이 화면에 하나 있다")
    void collection_openerAndPicker() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, null, true);
        collectionsAre(new com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse(null, null));

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<dt>BIOS 자료 수집</dt>")))
                .andExpect(content().string(containsString("data-server-picker-opener")))
                .andExpect(content().string(containsString("data-fetch-url=\"/management/bios/10/bios/7/collection/servers\"")))
                .andExpect(content().string(containsString("data-action-url=\"/management/bios/10/bios/7/collection\"")))
                .andExpect(content().string(containsString("data-subject=\"BIOS F32 F32\"")))
                // 승인된 펌웨어의 칸에도 버튼이 있다(재수집은 여기서만 시작한다)
                .andExpect(content().string(containsString("data-fetch-url=\"/management/bios/10/bios/8/collection/servers\"")))
                .andExpect(content().string(containsString("id=\"firmwareCollectionPicker\"")))
                // 조회 창이다(S25-8). 넓은 판이고, 목록 상자는 밀지 않고 조회 표만 창 안에서 민다
                .andExpect(content().string(containsString("class=\"n-card cm-card cm-card-wide cm-card-picker\"")))
                .andExpect(content().string(containsString("<div class=\"n-picker-body n-picker-body-lookup\" data-server-picker-body")))
                // 검색칸과 표는 폼 밖이고, 폼에는 고른 서버의 숨은 값과 버튼만 있다. 바깥의 어두운 자리로는 닫히지 않는다
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern(
                        "(?s).*data-server-picker-body[^>]*></div>\\s*<form[^>]*data-server-picker-form>\\s*"
                                + "<input type=\"hidden\" name=\"guestServerId\" data-server-picker-choice>.*")))
                .andExpect(content().string(containsString("<div class=\"cm-backdrop\"></div>")))
                .andExpect(content().string(containsString("data-prompt=\"수집할 서버를 골라야 합니다.\" data-chosen=\"고른 서버: \"")))
                .andExpect(content().string(containsString("data-server-picker-submit disabled>수집 시작</button>")))
                .andExpect(content().string(containsString("data-load-failed=\"서버 목록을 불러오지 못했습니다. 다시 시도해야 합니다.\"")))
                .andExpect(content().string(containsString("/global/picker-search.js")))
                .andExpect(content().string(containsString("/global/picker-multi.js")))
                .andExpect(content().string(containsString("/management/bios/bios-collection-server-picker.js")))
                .andExpect(content().string(not(containsString("/provisioning/bios-collection.js"))))
                .andExpect(content().string(not(containsString(IN_USE))));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("수집 중인 펌웨어: 필드에 단계와 서버 링크가 보이고 [BIOS 자료 수집] 과 [삭제] 가 가드와 같은 문장으로 막힌다. 다른 펌웨어의 [삭제] 는 그대로다")
    void collection_runningBlocksStartAndTrash() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, IN_USE, false);
        collectionsAre(new com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse(
                IN_USE, shown("굽는 중", true, false, false, false, null, null)));
        given(biosLifecycleService.softDeleteBlockReasons(any())).willReturn(Map.of(7L, IN_USE));

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-blue\">굽는 중</span>")))
                .andExpect(content().string(containsString("href=\"/provisioning/server/" + COLLECTING_SERVER + "\">srv-01</a>")))
                .andExpect(content().string(containsString("2026-12-08 03:00")))
                .andExpect(content().string(not(containsString("data-fetch-url=\"/management/bios/10/bios/7/collection/servers\""))))
                .andExpect(content().string(matchesPattern("(?s).*data-tooltip=\"" + java.util.regex.Pattern.quote(IN_USE)
                        + "\">\\s*<button type=\"button\" class=\"n-btn n-btn-secondary\" disabled>BIOS 자료 수집</button>.*")))
                .andExpect(content().string(matchesPattern("(?s).*data-tooltip=\"" + java.util.regex.Pattern.quote(IN_USE)
                        + "\">\\s*<button type=\"button\" class=\"n-btn n-btn-outline-danger\" disabled>삭제</button>.*")))
                .andExpect(content().string(not(containsString("action=\"/management/bios/10/bios/7/delete\""))))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/8/delete\"")));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("확인 필요로 닫힌 수집: 주의 배지와 문장, 다음 할 일이 필드에 보인다. 진행 중이 아니므로 버튼은 열려 있다")
    void collection_needsReviewShown() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, null, true);
        collectionsAre(new com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse(
                null, shown("버전 확인 완료", false, false, false, true,
                "BMC 에서 받은 BIOS 자료를 저장하지 않았습니다. 속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 2개가 있습니다.",
                "자료를 바꾸려면 최고 관리자가 승인을 취소한 뒤 다시 수집해야 합니다.")));

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-orange\">확인 필요</span>")))
                .andExpect(content().string(containsString("BMC 에서 받은 BIOS 자료를 저장하지 않았습니다. 속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 2개가 있습니다.")))
                .andExpect(content().string(containsString("자료를 바꾸려면 최고 관리자가 승인을 취소한 뒤 다시 수집해야 합니다.")))
                .andExpect(content().string(containsString("data-fetch-url=\"/management/bios/10/bios/7/collection/servers\"")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/delete\"")));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("사용자 등급: [BIOS 자료 수집] 은 비활성이고 여는 버튼이 없다. 화면 위 안내 띠가 수집을 말하지 않으므로 수집 등급의 사유를 버튼 곁에 둔다")
    void collection_userRole() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, MATERIAL_DENIED, false);
        collectionsAre(new com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse(null, null));

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesPattern("(?s).*data-tooltip=\"BIOS 자료 수집은 관리자만 할 수 있습니다.\">\\s*"
                        + "<button type=\"button\" class=\"n-btn n-btn-secondary\" disabled>BIOS 자료 수집</button>.*")))
                .andExpect(content().string(not(containsString("data-collection-opener"))))
                .andExpect(content().string(containsString(EDIT_DENIED)));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("휴지통 펌웨어의 칸에는 BIOS 자료 수집의 필드도 버튼도 없다")
    void collection_notOnTrashedFirmware() throws Exception {
        board(null, bios(9L, "F30", true));
        given(approvalQueryService.forFirmwares(any(), any())).willReturn(Map.of());
        given(materialQueryService.forFirmwares(any(), any())).willReturn(Map.of());
        given(collectionStatusProvider.statusOf(any())).willReturn(Map.of(
                9L, new com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse(
                        "휴지통에 있는 펌웨어입니다.", null)));

        mvc.perform(get("/management/bios").param("includeDeleted", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<dt>BIOS 자료 수집</dt>"))))
                .andExpect(content().string(not(containsString(">BIOS 자료 수집</button>"))))
                .andExpect(content().string(not(containsString("data-collection-opener"))));
    }
}
