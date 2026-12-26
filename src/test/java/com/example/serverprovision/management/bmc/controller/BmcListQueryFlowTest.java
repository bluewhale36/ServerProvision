package com.example.serverprovision.management.bmc.controller;

import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S8-3 — BMC 목록의 조회 띠 흐름(HTTP 계층).
 *
 * <p>조건 바인딩(서비스 인자) · 조회 띠 렌더(선택 보존 속성 · 조건만 푼 초기화 주소) · 조건 중 빈 결과 안내 ·
 * 오류값 400 · 상태 변경 뒤 리다이렉트의 조건 보존({@code ReturnQueryInterceptor}). 서비스는 mock 이고
 * 컨트롤러 · 바인딩 · 인터셉터 · 템플릿은 실제로 실행된다.</p>
 */
@WebMvcTest(controllers = {BmcMetadataController.class, BmcLifecycleController.class})
class BmcListQueryFlowTest {

    @Autowired MockMvc mvc;

    @MockitoBean UserPurgeService userPurgeService;   // HF31 — 컨트롤러 의존성(영구 삭제 단일 진입점)
    @MockitoBean com.example.serverprovision.management.bmc.service.BmcService bmcService;
    @MockitoBean com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService boardModelService;
    @MockitoBean com.example.serverprovision.management.bmc.service.BmcLifecycleService bmcLifecycleService;
    @MockitoBean com.example.serverprovision.global.lifecycle.DeleteIntentRegistry deleteIntentRegistry;

    @MockitoBean com.example.serverprovision.global.trash.service.TypedNameVerifier typedNameVerifier;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @Test
    @DisplayName("GET /management/bmc — 조건이 ResourceListQuery 로 묶여 서비스에 가고, 조회 띠가 값 · 선택 보존 · 조건만 푼 초기화 주소를 그린다")
    void list_bindsQuery_rendersBar() throws Exception {
        given(bmcService.findAllGrouped(any())).willReturn(List.of());
        mvc.perform(get("/management/bmc?q=ab&enabled=false&deprecated=true&includeDeleted=true&selectBoardId=10&selectId=5"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-list-query")))
                .andExpect(content().string(containsString("data-list-keep=\"selectBoardId selectId\"")))
                .andExpect(content().string(containsString("value=\"ab\"")))
                .andExpect(content().string(containsString("href=\"/management/bmc?includeDeleted=true&amp;selectBoardId=10&amp;selectId=5\"")));

        verify(bmcService).findAllGrouped(new ResourceListQuery("ab", false, true, true));
    }

    @Test
    @DisplayName("GET /management/bmc — 조건 중 결과 0 건이면 '조건에 맞는 항목이 없습니다' · 조건이 없으면 그 안내가 없다")
    void list_filteredEmpty_showsGuideOnlyWhenFiltered() throws Exception {
        given(bmcService.findAllGrouped(any())).willReturn(List.of());
        mvc.perform(get("/management/bmc?q=zz"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("조건에 맞는 항목이 없습니다.")));
        mvc.perform(get("/management/bmc"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("조건에 맞는 항목이 없습니다."))));
    }

    @Test
    @DisplayName("GET /management/bmc?enabled=maybe — 알 수 없는 값은 바인딩 400 · 서비스는 불리지 않는다")
    void list_invalidFlag_400() throws Exception {
        mvc.perform(get("/management/bmc?enabled=maybe"))
                .andExpect(status().isBadRequest());

        verify(bmcService, never()).findAllGrouped(any());
    }

    @Test
    @DisplayName("POST /management/bmc/10/bmc/5/toggle — returnQuery 의 조건 · 묶음 선택이 리다이렉트에 붙고 옛 selectId 는 버려진다(S8-3 Q1)")
    void stateChange_redirectKeepsListQuery() throws Exception {
        mvc.perform(post("/management/bmc/10/bmc/5/toggle")
                        .param("returnQuery", "/management/bmc?q=F1&selectBoardId=10&selectId=9"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/management/bmc?selectId=5&q=F1&selectBoardId=10"));
    }

    @Test
    @DisplayName("POST /management/bmc/10/bmc/5/toggle — returnQuery 가 다른 화면 경로면 리다이렉트를 건드리지 않는다")
    void stateChange_foreignReturnPath_ignored() throws Exception {
        mvc.perform(post("/management/bmc/10/bmc/5/toggle")
                        .param("returnQuery", "/management/setting?q=ab"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/management/bmc?selectId=5"));
    }

    @Test
    @DisplayName("GET /management/bmc — 조건이 걸리면 순위 드래그를 끄고 같은 자리에 꺼진 핸들 + 프로젝트 툴팁 · 조건이 없으면 켠다(plan D8 · CP6 수정)")
    void list_filtered_disablesRankDrag() throws Exception {
        given(bmcService.findAllGrouped(any())).willReturn(List.of(new com.example.serverprovision.management.bmc.dto.response.BoardWithBmcListResponse(
                10L, com.example.serverprovision.management.board.enums.Vendor.GIGABYTE, "Gigabyte", "MS03-CE0", false, 5L, List.of(new com.example.serverprovision.management.bmc.dto.response.BmcResponse(
                5L, 10L, "fw", "F10", "/fw/F10", "startup.nsh", "h", 1, 1L, null,
                com.example.serverprovision.global.marker.IntegrityStatus.NOT_VERIFIED,
                true, false, false, false, false, false)))));

        mvc.perform(get("/management/bmc?q=ab"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-rank-enabled=\"false\"")))
                .andExpect(content().string(containsString("n-rank-handle n-rank-handle-disabled")))
                .andExpect(content().string(containsString("data-tooltip=\"조건이 걸린 동안에는 순서를 바꿀 수 없습니다.")));
        mvc.perform(get("/management/bmc"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-rank-enabled=\"true\"")))
                .andExpect(content().string(not(containsString("n-rank-handle-disabled"))))
                .andExpect(content().string(containsString("data-tooltip=\"끌어서 순서 변경\"")));
    }

    @Test
    @DisplayName("POST 삭제 — 컨트롤러가 정한 묶음 선택(selectBoardId)은 유지되고 조건만 덧붙는다")
    void softDelete_keepsControllerBoardSelection() throws Exception {
        mvc.perform(post("/management/bmc/10/bmc/5/delete")
                        .param("returnQuery", "/management/bmc?q=F1&selectBoardId=7&selectId=5"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/management/bmc?selectBoardId=10&q=F1"));
    }

    @Test
    @DisplayName("GET /management/bmc: 상세 칸은 기본 정보, 상태 정보, 기타 세 구획이다. '최신' 은 이름 라벨의 형제(제조사는 라벨 안)이고 활성 토글 폼은 확인 창 표지를 단다")
    void list_detailSectionsAndMarkerOutsideLabel() throws Exception {
        given(bmcService.findAllGrouped(any())).willReturn(List.of(new com.example.serverprovision.management.bmc.dto.response.BoardWithBmcListResponse(
                10L, com.example.serverprovision.management.board.enums.Vendor.GIGABYTE, "Gigabyte", "MS03-CE0", false, 5L, List.of(new com.example.serverprovision.management.bmc.dto.response.BmcResponse(
                5L, 10L, "fw", "F10", "/fw/F10", "startup.nsh", "h", 1, 1L, null,
                com.example.serverprovision.global.marker.IntegrityStatus.NOT_VERIFIED,
                true, false, false, false, false, false)))));

        mvc.perform(get("/management/bmc"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern("(?s).*<div class=\"n-section\">기본 정보</div>.*<dt>설명</dt>.*"
                        + "<div class=\"n-section\">상태 정보</div>.*<dt>활성 상태</dt>.*<dt>사용 중단 권고</dt>.*"
                        + "<div class=\"n-section\">기타</div>.*<dt>저장 디렉토리</dt>.*<dt>무결성</dt>.*")))
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern("(?s).*<span>F10</span>\\s*</span>\\s*<span class=\"n-miller-latest\" data-latest-mark[^>]*>최신</span>.*")))
                // 제조사는 표지가 아니라 이름의 일부라 라벨 안에 남는다. 칸이 좁으면 제조사가 먼저 잘리고 모델명이 남는다
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern("(?s).*<span>MS03-CE0</span>\\s*<span class=\"n-note\">Gigabyte</span>\\s*</span>.*")))
                .andExpect(content().string(containsString("data-confirm-toggle=\"disable\" data-resource-label=\"BMC &#39;fw&#39;\"")))
                .andExpect(content().string(containsString("/management/common/confirm-toggle.js")))
                .andExpect(content().string(not(containsString("<dt>상태</dt>"))));
    }

    @Test
    @DisplayName("GET /management/bmc — 진행 중인 프로비저닝이 쓰는 펌웨어는 [삭제] 가 비활성이고 가드와 같은 사유가 보인다. 다른 펌웨어는 그대로다(HF74)")
    void list_deleteBlockedWhileRunning() throws Exception {
        String reason = "이 펌웨어를 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
        given(bmcService.findAllGrouped(any())).willReturn(List.of(new com.example.serverprovision.management.bmc.dto.response.BoardWithBmcListResponse(
                10L, com.example.serverprovision.management.board.enums.Vendor.GIGABYTE, "Gigabyte", "MS03-CE0", false, 5L, List.of(firmware(5L), firmware(6L)))));
        given(bmcLifecycleService.softDeleteBlockReasons(List.of(5L, 6L))).willReturn(java.util.Map.of(5L, reason));

        mvc.perform(get("/management/bmc"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"" + reason + "\"")))
                .andExpect(content().string(not(containsString("action=\"/management/bmc/10/bmc/5/delete\""))))
                .andExpect(content().string(containsString("action=\"/management/bmc/10/bmc/6/delete\"")));
    }

    @Test
    @DisplayName("POST /management/bmc/10/bmc/5/delete — 화면을 거치지 않은 요청도 409 와 같은 사유로 거절된다(HF74)")
    void delete_whileRunning_409() throws Exception {
        String reason = "이 펌웨어를 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
        org.mockito.BDDMockito.willThrow(new com.example.serverprovision.global.lifecycle.exception.ResourceInUseException(reason))
                .given(bmcLifecycleService).softDelete(5L);

        mvc.perform(post("/management/bmc/10/bmc/5/delete").accept(org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString(reason)));
    }

    private static com.example.serverprovision.management.bmc.dto.response.BmcResponse firmware(long id) {
        return new com.example.serverprovision.management.bmc.dto.response.BmcResponse(
                id, 10L, "fw" + id, "F" + id, "/fw/F" + id, "startup.nsh", "h", 1, 1L, null,
                com.example.serverprovision.global.marker.IntegrityStatus.NOT_VERIFIED,
                true, false, false, false, false, false);
    }
}
