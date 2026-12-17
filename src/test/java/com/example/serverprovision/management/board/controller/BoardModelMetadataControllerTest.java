package com.example.serverprovision.management.board.controller;

import static org.mockito.ArgumentMatchers.eq;

import java.util.Map;

import org.springframework.security.test.context.support.WithMockUser;




import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import com.example.serverprovision.global.lifecycle.LifecycleStage;
import com.example.serverprovision.management.board.dto.response.BoardModelResponse;
import com.example.serverprovision.management.board.dto.response.VendorGroupResponse;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.exception.DuplicateBoardModelException;
import com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * R3-2 — {@link BoardModelMetadataController} 통합 테스트 (메타 CRUD : list / new / create / edit / update).
 *
 * <p>fat {@code BoardModelController} 3분할 후의 회귀 안전망 — 분할로 advice 매핑 / HTTP status 가
 * 깨지지 않았음을 보장한다. 순수 리팩토링이므로 새 HTTP 행동은 없다.</p>
 *
 * <p>Mocking 은 {@link BoardModelMetadataService} 단까지만. controller 의 redirect / view 선택 +
 * {@code @ControllerAdvice} (Web / Api) 의 예외 → status 매핑은 실제로 실행된다.</p>
 *
 * <p>시나리오 9 : 성공 5 (list / newForm / editForm / create / update) + 400 2 (create 검증 / update 검증)
 * + 404 1 (editForm) + 409 1 (create 메타 충돌).</p>
 */
@WebMvcTest(controllers = BoardModelMetadataController.class)
@WithMockUser(roles = "ADMIN")   // 등록과 수정은 관리자 이상이다. 사용자 등급 시나리오만 메서드에서 덮는다
class BoardModelMetadataControllerTest {

    @Autowired MockMvc mvc;

    @MockitoBean BoardModelMetadataService boardModelService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;
    @MockitoBean com.example.serverprovision.management.board.service.metadata.BoardModelLifecycleService lifecycleService;
    @MockitoBean com.example.serverprovision.management.board.service.support.BoardSupportQueryService boardSupportQueryService;   // S23-2-3

    private static BoardModelResponse activeBoard() {
        return new BoardModelResponse(
                3L, Vendor.GIGABYTE, "P13R-E", "desc",
                true, false, false, LifecycleStage.ACTIVE, null);
    }

    // ==== 성공 2xx ====================================================

    @Test
    @DisplayName("GET /management/board — 목록 200 + list 뷰")
    void list_returns200() throws Exception {
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of(
                VendorGroupResponse.of(Vendor.GIGABYTE, List.of(activeBoard()))));

        mvc.perform(get("/management/board"))
                .andExpect(status().isOk())
                .andExpect(view().name("management/board/list"))
                .andExpect(model().attributeExists("boardGroups"));
    }

    // S8-3 — '삭제된 항목 포함' 은 조회 띠 폼 필드다(토글 스크립트 폐기) · inline onchange 부재 회귀.
    @Test
    @DisplayName("GET /management/board — '삭제된 항목 포함' 이 조회 띠 폼 필드 + 토글 스크립트 · inline onchange 부재")
    void renders_includeDeleted_asListQueryField() throws Exception {
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of());

        mvc.perform(get("/management/board"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"includeDeleted\"")))
                .andExpect(content().string(containsString("data-list-query")))
                .andExpect(content().string(not(containsString("include-deleted-toggle"))))
                .andExpect(content().string(not(containsString("onchange=\"window.location"))));
    }

    @Test
    @DisplayName("GET /management/board — 셋째 칸: 하위 자원 개수 · 상세 버튼 · 호환 자원 판 없음, 삭제 확인 문구는 개수 없이(S23-2-1 CP7)")
    void detailPane_withoutChildCounts() throws Exception {
        BoardModelResponse board = new BoardModelResponse(
                1L, Vendor.GIGABYTE, "MS03-CE0", "",
                true, false, false, LifecycleStage.ACTIVE, null);
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of(
                VendorGroupResponse.of(Vendor.GIGABYTE, List.of(board))));

        mvc.perform(get("/management/board"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-resource-extra=\"하위 BIOS, BMC, 드라이버, 유틸리티도 함께 삭제합니다.\"")))
                .andExpect(content().string(containsString("함께 사용 중단을 권고합니다")))
                .andExpect(content().string(not(containsString("호환 자원"))))
                .andExpect(content().string(not(containsString("호환 BIOS"))))
                .andExpect(content().string(not(containsString(">상세</a>"))));
    }

    @Test
    @DisplayName("GET /management/board — 관리자: BIOS 자료 표는 이 화면에 없다(BIOS 펌웨어 화면이 다룬다). 등록과 수정, 상태 전환은 활성이다")
    void detailPane_adminActions_noBiosMaterials() throws Exception {
        BoardModelResponse board = new BoardModelResponse(
                1L, Vendor.GIGABYTE, "MS73-HB1", "", true, false, false, LifecycleStage.ACTIVE, null);
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of(
                VendorGroupResponse.of(Vendor.GIGABYTE, List.of(board))));

        mvc.perform(get("/management/board"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("BIOS 자료"))))
                .andExpect(content().string(not(containsString("bios-materials"))))
                .andExpect(content().string(not(containsString("confirmMaterialDeleteModal"))))
                .andExpect(content().string(containsString("href=\"/management/board/new\"")))
                .andExpect(content().string(containsString("<a href=\"/management/board/1/edit\"")))
                .andExpect(content().string(containsString("action=\"/management/board/1/toggle\"")))
                .andExpect(content().string(not(containsString("메인보드는 관리자만 등록하거나 바꿀 수 있습니다."))));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("GET /management/board — 사용자 등급: 등록, 수정, 삭제, 상태 전환이 비활성이고 그 사유는 화면 위 안내 판과 버튼의 말풍선이 말한다(터치 기기의 아래 글자는 끈다). 링크와 폼은 그리지 않는다")
    void detailPane_userBlocked() throws Exception {
        BoardModelResponse board = new BoardModelResponse(
                1L, Vendor.GIGABYTE, "MS73-HB1", "", true, false, false, LifecycleStage.ACTIVE, null);
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of(
                VendorGroupResponse.of(Vendor.GIGABYTE, List.of(board))));

        mvc.perform(get("/management/board"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "<div class=\"n-alert n-alert-info n-alert-arrive\" role=\"status\">메인보드는 관리자만 등록하거나 바꿀 수 있습니다.</div>")))
                .andExpect(content().string(containsString("data-tooltip=\"메인보드는 관리자만 등록하거나 바꿀 수 있습니다.\" data-tooltip-touch=\"off\"")))
                .andExpect(content().string(containsString("<button type=\"button\" class=\"n-btn n-btn-primary\" disabled>+ 메인보드 모델 등록</button>")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-secondary\" disabled>수정</button>")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-outline-danger\" disabled>삭제</button>")))
                .andExpect(content().string(containsString("disabled>비활성화</button>")))
                .andExpect(content().string(containsString("disabled>사용 중단 권고</button>")))
                .andExpect(content().string(not(containsString("href=\"/management/board/new\""))))
                .andExpect(content().string(not(containsString("/management/board/1/edit"))))
                .andExpect(content().string(not(containsString("action=\"/management/board/1/toggle\""))))
                .andExpect(content().string(not(containsString("action=\"/management/board/1/delete\""))))
                .andExpect(content().string(not(containsString("action=\"/management/board/1/deprecate\""))));
    }

    // ==== 403 — 등급 가드(경로 인터셉터) ================================

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("POST /management/board (JSON) — 사용자 등급의 등록은 403 이고 본문이 화면 사유와 같다. 서비스에 닿지 않는다")
    void create_userForbidden_returns403() throws Exception {
        mvc.perform(post("/management/board")
                        .accept(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("vendor", "GIGABYTE")
                        .param("modelName", "P13R-E")
                        .param("description", "desc"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("메인보드는 관리자만 등록하거나 바꿀 수 있습니다.")));
        org.mockito.Mockito.verify(boardModelService, org.mockito.Mockito.never()).create(any());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("POST /management/board/{id}/edit — 사용자 등급의 수정은 403 이다")
    void update_userForbidden_returns403() throws Exception {
        mvc.perform(post("/management/board/3/edit")
                        .accept(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("modelName", "P13R-E-rev2")
                        .param("description", "new desc"))
                .andExpect(status().isForbidden());
        org.mockito.Mockito.verify(boardModelService, org.mockito.Mockito.never()).update(any(), any());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("GET /management/board/new, /{id}/edit — 사용자 등급은 등록과 수정 화면을 여는 요청부터 403 이다. 목록은 열린다")
    void formScreens_userForbidden_returns403() throws Exception {
        for (String screen : new String[]{"/management/board/new", "/management/board/3/edit"}) {
            mvc.perform(get(screen).accept(org.springframework.http.MediaType.APPLICATION_JSON))
                    .andExpect(status().isForbidden())
                    .andExpect(content().string(containsString("메인보드는 관리자만 등록하거나 바꿀 수 있습니다.")));
        }
        org.mockito.Mockito.verify(boardModelService, org.mockito.Mockito.never()).findById(any());

        given(boardModelService.findAllGrouped(any())).willReturn(java.util.List.of());
        mvc.perform(get("/management/board")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /management/board/new — 신규 폼 200 + new 뷰")
    void newForm_returns200() throws Exception {
        mvc.perform(get("/management/board/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("management/board/new"))
                .andExpect(model().attributeExists("boardModelForm", "vendorOptions"));
    }

    @Test
    @DisplayName("GET /management/board/{id}/edit — 수정 폼 200 + edit 뷰")
    void editForm_returns200() throws Exception {
        given(boardModelService.findById(3L)).willReturn(activeBoard());

        mvc.perform(get("/management/board/3/edit"))
                .andExpect(status().isOk())
                .andExpect(view().name("management/board/edit"))
                .andExpect(model().attributeExists("boardModelForm", "boardModelId", "vendorLabel"));
    }

    @Test
    @DisplayName("POST /management/board (JSON) — 생성 성공 200 + redirect body")
    void create_success_returns200WithRedirect() throws Exception {
        given(boardModelService.create(any())).willReturn(42L);

        mvc.perform(post("/management/board")
                        .param("vendor", "GIGABYTE")
                        .param("modelName", "P13R-E")
                        .param("description", "desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.redirect").value("/management/board?selectId=42"));
    }

    @Test
    @DisplayName("POST /management/board/{id}/edit — 수정 성공 302 redirect (selectId 보존)")
    void update_success_returns302() throws Exception {
        // boardModelService.update 는 void — 기본 mock 동작(do nothing) 사용.

        mvc.perform(post("/management/board/3/edit")
                        .param("modelName", "P13R-E-rev2")
                        .param("description", "new desc"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/management/board?selectId=3"));
    }

    // ==== 400 검증 실패 ===============================================

    @Test
    @DisplayName("POST /management/board (JSON) — modelName 누락 → 400 + fieldErrors")
    void create_validationFailure_returns400() throws Exception {
        mvc.perform(post("/management/board")
                        .param("vendor", "GIGABYTE")
                        .param("modelName", "")
                        .param("description", "desc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors").isArray())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("modelName"));
    }

    @Test
    @DisplayName("HF4-2 : POST /management/board (JSON) — description 1,025자 → 400 + fieldErrors[description] (길이 계약)")
    void create_descriptionOverLimit_returns400() throws Exception {
        mvc.perform(post("/management/board")
                        .param("vendor", "GIGABYTE")
                        .param("modelName", "P13R-E")
                        .param("description", "가".repeat(1025)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("description"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("설명은 1024자 이하로 입력해야 합니다."));
    }

    @Test
    @DisplayName("POST /management/board/{id}/edit — modelName 누락 → 폼 뷰 재렌더(200, edit)")
    void update_validationFailure_rerendersForm() throws Exception {
        given(boardModelService.findById(3L)).willReturn(activeBoard());

        mvc.perform(post("/management/board/3/edit")
                        .param("modelName", "")
                        .param("description", "desc"))
                .andExpect(status().isOk())
                .andExpect(view().name("management/board/edit"))
                .andExpect(model().attributeExists("boardModelId", "vendorLabel"));
    }

    // ==== 404 ========================================================

    @Test
    @DisplayName("GET /management/board/{id}/edit — 없는 id → BoardModelNotFound 404 (advice)")
    void editForm_notFound_returns404() throws Exception {
        willThrow(new BoardModelNotFoundException(999L))
                .given(boardModelService).findById(999L);

        mvc.perform(get("/management/board/999/edit"))
                .andExpect(status().isNotFound());
    }

    // ==== 409 ========================================================

    @Test
    @DisplayName("HF26 POST /management/board (JSON) — 휴지통에 같은 (제조사, 모델명) → 409 + 모델명 칸에 복구 안내")
    void create_sameModelInTrash_returns409WithRestoreGuidance() throws Exception {
        com.example.serverprovision.management.board.entity.BoardModel trashed =
                com.example.serverprovision.management.board.entity.BoardModel.builder()
                        .vendor(com.example.serverprovision.management.board.enums.Vendor.GIGABYTE)
                        .modelName("P13R-E").build();
        trashed.softDelete();
        willThrow(DuplicateBoardModelException.againstRegistration(trashed)).given(boardModelService).create(any());

        mvc.perform(post("/management/board")
                        .accept(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("vendor", "GIGABYTE")
                        .param("modelName", "P13R-E")
                        .param("description", "desc"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("modelName"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value(
                        org.hamcrest.Matchers.containsString("휴지통에서 복구하거나 영구 삭제한 뒤 등록해야 합니다")));
    }

    @Test
    @DisplayName("HF26 GET /management/board?includeDeleted=true — 참조가 남은 휴지통 보드는 [영구 삭제] disabled + 사유 tooltip")
    void list_trashedBoardWithReferences_rendersDisabledPurge() throws Exception {
        String reason = "이 메인보드 모델을 참조하는 다음 항목이 남아 있어 영구 삭제할 수 없습니다: 등록된 서버 2 대.";
        BoardModelResponse trashed = new BoardModelResponse(
                7L, Vendor.GIGABYTE, "MS74-HB0", "", false, false, true, LifecycleStage.SOFT_DELETED, reason);
        given(boardModelService.findAllGrouped(any())).willReturn(List.of(VendorGroupResponse.of(Vendor.GIGABYTE, List.of(trashed))));

        mvc.perform(get("/management/board").param("includeDeleted", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"" + reason + "\"")))
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern(
                        "(?s).*<button type=\"submit\" class=\"n-btn n-btn-danger\"\\s+disabled=\"disabled\">영구 삭제</button>.*")));
    }

    @Test
    @DisplayName("HF26 CP5 D-2 — 이름 수정이 같은 (제조사, 모델명) 과 겹치면 수정 폼을 다시 그리고 모델명 칸에 이름 수정용 안내를 싣는다")
    void update_renameConflict_rerendersFormWithFieldError() throws Exception {
        String reason = "휴지통에 같은 이름의 메인보드 모델이 있습니다(Asus P13R-E-rev2). 다른 이름을 쓰거나 휴지통의 모델을 영구 삭제해야 합니다.";
        given(boardModelService.renameConflictReason(3L, "P13R-E-rev2")).willReturn(reason);
        given(boardModelService.findById(3L)).willReturn(activeBoard());

        mvc.perform(post("/management/board/3/edit")
                        .param("modelName", "P13R-E-rev2")
                        .param("description", "desc"))
                .andExpect(status().isOk())
                .andExpect(view().name("management/board/edit"))
                .andExpect(model().attributeHasFieldErrors("boardModelForm", "modelName"))
                .andExpect(content().string(containsString(reason)));
        org.mockito.Mockito.verify(boardModelService, org.mockito.Mockito.never()).update(any(), any());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("S23-2-3 GET /management/board — 셋째 칸 '지원 상태' 행(미검증 배지 · [지원으로 승인]) · 둘째 칸 '미검증' 표지")
    void supportRow_unverified() throws Exception {
        BoardModelResponse board = new BoardModelResponse(
                1L, Vendor.GIGABYTE, "MS73-HB1", "", true, false, false, LifecycleStage.ACTIVE, null);
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of(
                VendorGroupResponse.of(Vendor.GIGABYTE, List.of(board))));
        given(boardSupportQueryService.forBoards(eq(List.of(1L)), any())).willReturn(Map.of(1L,
                new com.example.serverprovision.management.board.dto.response.BoardSupportResponse("미검증", false, null, null, null)));

        mvc.perform(get("/management/board"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<dt>지원 상태</dt>")))
                .andExpect(content().string(containsString("/management/board/1/support/approve")))
                .andExpect(content().string(containsString(">지원으로 승인</button>")))
                .andExpect(content().string(containsString("<span class=\"n-note\">미검증</span>")));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("GET /management/board: 셋째 칸의 읽기 전용 네 필드와 지원 상태 배지가 조각으로 뗀 뒤에도 같은 자리에 같은 값으로 그려진다. 상세는 기본 정보와 상태 정보 두 구획이다")
    void detailPane_readOnlyRowsAndSupportBadgeThroughFragments() throws Exception {
        BoardModelResponse deprecatedBoard = new BoardModelResponse(
                7L, Vendor.GIGABYTE, "MS04-CE0", "", true, true, false, LifecycleStage.ACTIVE, null);
        BoardModelResponse describedBoard = new BoardModelResponse(
                8L, Vendor.GIGABYTE, "MS73-HB1", "2U 서버용", true, false, false, LifecycleStage.ACTIVE, null);
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of(
                VendorGroupResponse.of(Vendor.GIGABYTE, List.of(deprecatedBoard, describedBoard))));
        given(boardSupportQueryService.forBoards(eq(List.of(7L, 8L)), any())).willReturn(Map.of(
                7L, new com.example.serverprovision.management.board.dto.response.BoardSupportResponse("미검증", false, null, null, null),
                8L, new com.example.serverprovision.management.board.dto.response.BoardSupportResponse("지원", true, null, null, null)));

        String html = mvc.perform(get("/management/board"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String vendorName = Vendor.GIGABYTE.getDisplayName();
        // 조각의 인자 순서가 바뀌면 제조사와 모델명이 뒤바뀐다. 값이 제 라벨 아래에 있는지 본다.
        assertThat(html).containsPattern("<dt>ID</dt>\\s*<dd>7</dd>");
        assertThat(html).containsPattern("<dt>제조사</dt>\\s*<dd class=\"n-strong\">" + vendorName + "</dd>");
        assertThat(html).containsPattern("<dt>모델명</dt>\\s*<dd>\\s*<span>MS04-CE0</span>\\s*<span class=\"n-badge n-badge-yellow n-meta\">사용 중단</span>");
        assertThat(html).containsPattern("<dt>모델명</dt>\\s*<dd>\\s*<span>MS73-HB1</span>\\s*</dd>");
        assertThat(html).containsPattern("<dt>설명</dt>\\s*<dd>-</dd>");
        assertThat(html).containsPattern("<dt>설명</dt>\\s*<dd>2U 서버용</dd>");
        // 지원 상태가 상태 정보 구획의 첫 필드다
        assertThat(html).containsPattern("<div class=\"n-section\">기본 정보</div>\\s*<dl class=\"n-accordion-fields\">");
        assertThat(html).containsPattern("<div class=\"n-section\">상태 정보</div>\\s*<dl class=\"n-accordion-fields\">\\s*"
                + "(<!--.*?-->\\s*)?<div class=\"n-accordion-field\">\\s*<dt>지원 상태</dt>");
        // 지원 상태 배지는 조각이 그리고, 승인과 되돌리기 조작은 행에 그대로 붙는다.
        assertThat(html).contains("<span class=\"n-badge n-badge-gray\">미검증</span>");
        assertThat(html).contains("<span class=\"n-badge n-badge-green\">지원</span>");
        assertThat(html).contains("/management/board/7/support/approve");
        assertThat(html).contains("/management/board/8/support/revoke");
        // MA12: 승인과 되돌리기 폼은 확인 창 표지를 달고, 문장의 대상 이름은 활성 토글과 같은 값이다.
        assertThat(html).containsPattern("action=\"/management/board/7/support/approve\" method=\"post\"\\s*"
                + "data-confirm-toggle=\"support-approve\" data-resource-label=\"메인보드 모델 &#39;" + vendorName + " MS04-CE0&#39;\"");
        assertThat(html).containsPattern("action=\"/management/board/8/support/revoke\" method=\"post\"\\s*"
                + "data-confirm-toggle=\"support-revoke\" data-resource-label=\"메인보드 모델 &#39;" + vendorName + " MS73-HB1&#39;\"");
        // 활성 상태와 사용 중단 권고의 조작 필드는 조각 밖에 그대로 있다. 활성 토글은 확인 창 표지를 단다.
        assertThat(html).contains("<dt>활성 상태</dt>");
        assertThat(html).contains("<dt>사용 중단 권고</dt>");
        assertThat(html).contains("data-confirm-toggle=\"disable\" data-resource-label=\"메인보드 모델 &#39;" + vendorName + " MS04-CE0&#39;\"");
        assertThat(html).doesNotContain("<th>상태</th>");
        // 상세 dl 의 격자는 accordion.css 가 그린다. 이 화면은 n-detail-table 을 쓰던 화면이라 시트를 싣지 않았다(CP4 디자인 검수)
        assertThat(html).contains("href=\"/css/accordion.css\"");
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("S23-2-3 GET /management/board — 지원 보드: [미검증으로 되돌리기] 비활성 + 권한 사유 · 바꾼 시각 · 사람")
    void supportRow_supportedBlocked() throws Exception {
        BoardModelResponse board = new BoardModelResponse(
                1L, Vendor.GIGABYTE, "MS73-HB1", "", true, false, false, LifecycleStage.ACTIVE, null);
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of(
                VendorGroupResponse.of(Vendor.GIGABYTE, List.of(board))));
        given(boardSupportQueryService.forBoards(eq(List.of(1L)), any())).willReturn(Map.of(1L,
                new com.example.serverprovision.management.board.dto.response.BoardSupportResponse("지원", true,
                        "2026-11-21 16:00", "S23-2-3 배포", "지원 상태는 최고 관리자만 바꿀 수 있습니다.")));

        mvc.perform(get("/management/board"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"지원 상태는 최고 관리자만 바꿀 수 있습니다.\"")))
                .andExpect(content().string(containsString("disabled>미검증으로 되돌리기</button>")))
                .andExpect(content().string(containsString("2026-11-21 16:00 S23-2-3 배포")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("/management/board/1/support/revoke"))))
                // MA12: 막힌 버튼에는 폼이 없으므로 확인 창 표지도 없다.
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("data-confirm-toggle=\"support-"))));
    }

    @Test
    @DisplayName("GET /management/board — 하위 펌웨어로 BIOS 자료 수집이 진행 중인 메인보드는 [삭제] 가 비활성이고 가드와 같은 사유가 보인다(S25-5-3)")
    void detailPane_deleteBlockedWhileCollecting() throws Exception {
        String reason = "이 메인보드의 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
        BoardModelResponse busy = new BoardModelResponse(
                1L, Vendor.GIGABYTE, "MS73-HB1", "", true, false, false, LifecycleStage.ACTIVE, null);
        BoardModelResponse idle = new BoardModelResponse(
                2L, Vendor.GIGABYTE, "MS03-CE0", "", true, false, false, LifecycleStage.ACTIVE, null);
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of(
                VendorGroupResponse.of(Vendor.GIGABYTE, List.of(busy, idle))));
        given(lifecycleService.softDeleteBlockReason(1L)).willReturn(java.util.Optional.of(reason));
        given(lifecycleService.softDeleteBlockReason(2L)).willReturn(java.util.Optional.empty());

        mvc.perform(get("/management/board"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"" + reason + "\"")))
                .andExpect(content().string(not(containsString("action=\"/management/board/1/delete\""))))
                .andExpect(content().string(containsString("action=\"/management/board/2/delete\"")));
    }
}
