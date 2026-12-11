package com.example.serverprovision.management.bios.controller;

import org.springframework.security.test.context.support.WithMockUser;
import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import com.example.serverprovision.global.exception.TypedNameMismatchException;
import com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService;
import com.example.serverprovision.management.bios.service.BiosService;
import com.example.serverprovision.management.bios.service.BiosUploadIntentService;
import com.example.serverprovision.management.bios.service.BiosVerificationLauncher;
import com.example.serverprovision.management.common.filesystem.service.DirectoryBrowseService;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S5-2-2 — BIOS 영구 삭제 (purge) 의 typed-name 검증 흐름 통합 테스트. 2 시나리오.
 */
@WebMvcTest(controllers = {
        BiosLifecycleController.class,
        BiosMetadataController.class
})
@WithMockUser(roles = "ADMIN")   // BIOS 펌웨어와 메인보드의 상태 변경은 관리자 이상이다(경로 가드)
class BiosControllerPurgeFlowTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.example.serverprovision.global.trash.service.TypedNameVerifier typedNameVerifier;

    @Autowired MockMvc mvc;

    @MockitoBean com.example.serverprovision.management.bios.service.approval.BiosFirmwareApprovalQueryService approvalQueryService;
    @MockitoBean com.example.serverprovision.provisioning.biossetting.service.BiosMaterialQueryService materialQueryService;
    @MockitoBean BiosService biosService;
    @MockitoBean UserPurgeService userPurgeService;   // HF31 — 영구 삭제 단일 진입점
    @MockitoBean com.example.serverprovision.management.bios.service.BiosFirmwareFilePolicy biosFirmwareFilePolicy;
    @MockitoBean com.example.serverprovision.management.bios.service.BiosLifecycleService biosLifecycleService;
    @MockitoBean com.example.serverprovision.management.bios.service.BiosRegistrationService biosRegistrationService;
    @MockitoBean com.example.serverprovision.management.bios.service.BiosIntegrityService biosIntegrityService;
    @MockitoBean BiosUploadIntentService biosUploadIntentService;
    @MockitoBean com.example.serverprovision.management.bios.service.BiosNudgeService biosNudgeService;
    @MockitoBean BoardModelMetadataService boardModelService;
    @MockitoBean BiosVerificationLauncher biosVerificationLauncher;
    @MockitoBean DirectoryBrowseService directoryBrowseService;
    @MockitoBean com.example.serverprovision.global.lifecycle.DeleteIntentRegistry deleteIntentRegistry;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;
    @MockitoBean com.example.serverprovision.management.bios.spi.BiosFirmwareCollectionStatusProvider collectionStatusProvider;

    @Test
    @DisplayName("BIOS purge — typedName 일치 → 302 redirect")
    void purge_typedNameMatches_returns302() throws Exception {
        willDoNothing().given(userPurgeService)
                .purge(eq(ResourceType.BIOS_BUNDLE), eq(5L), eq("R23_MS73-HB1_Uni"));

        mvc.perform(post("/management/bios/2/bios/5/purge")
                        .param("typedName", "R23_MS73-HB1_Uni"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location",
                        "/management/bios?selectBoardId=2&includeDeleted=true"));
    }

    @Test
    @DisplayName("BIOS purge — typedName 불일치 → 400")
    void purge_typedNameMismatch_returns400() throws Exception {
        willThrow(new TypedNameMismatchException("R23_MS73-HB1_Uni", "wrong"))
                .given(userPurgeService)
                .purge(eq(ResourceType.BIOS_BUNDLE), eq(5L), eq("wrong"));

        mvc.perform(post("/management/bios/2/bios/5/purge").param("typedName", "wrong"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("BIOS purge — URL forging (다른 board) → 404 via assertBelongsToBoard")
    void purge_forgedBoardId_returns404() throws Exception {
        // R4-3 — controller 가 purge 직전 assertBelongsToBoard 로 forging 차단.
        willThrow(new com.example.serverprovision.management.bios.exception.BiosNotFoundException(99L, 5L))
                .given(biosLifecycleService).assertBelongsToBoard(eq(5L), eq(99L));

        mvc.perform(post("/management/bios/99/bios/5/purge").param("typedName", "anything"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("BIOS purge — BIOS 세팅 템플릿이 쓰는 펌웨어는 409 이고 본문에 가드의 사유가 실린다")
    void purge_referencedByTemplate_returns409WithReason() throws Exception {
        String reason = "이 BIOS 펌웨어를 참조하는 다음 항목이 남아 있어 영구 삭제할 수 없습니다: BIOS 세팅 템플릿 3 개.";
        willThrow(new com.example.serverprovision.management.bios.exception.IllegalBiosStateException(reason))
                .given(userPurgeService)
                .purge(eq(ResourceType.BIOS_BUNDLE), eq(5L), eq("R23_MS73-HB1_Uni"));

        mvc.perform(post("/management/bios/2/bios/5/purge").param("typedName", "R23_MS73-HB1_Uni")
                        .accept(org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value(reason));
    }

    @Test
    @DisplayName("GET /management/bios — 템플릿이 쓰는 휴지통 펌웨어는 [영구 삭제] 가 비활성이고 사유가 곁에 실린다")
    void list_referencedFirmware_rendersDisabledPurgeWithReason() throws Exception {
        String reason = "이 BIOS 펌웨어를 참조하는 다음 항목이 남아 있어 영구 삭제할 수 없습니다: BIOS 세팅 템플릿 3 개.";
        var blocked = new com.example.serverprovision.management.bios.dto.response.BiosResponse(
                7L, 3L, "R23_MS73-HB1_Uni", "R23", "/opt/bios/gigabyte/ms73-hb1/r23", "flash.nsh", "hash-stub",
                0, 0L, null, com.example.serverprovision.global.marker.IntegrityStatus.NOT_VERIFIED,
                false, true, false, false, false, false, false, reason);
        var free = new com.example.serverprovision.management.bios.dto.response.BiosResponse(
                8L, 3L, "R22_MS73-HB1_Uni", "R22", "/opt/bios/gigabyte/ms73-hb1/r22", "flash.nsh", "hash-stub",
                0, 0L, null, com.example.serverprovision.global.marker.IntegrityStatus.NOT_VERIFIED,
                false, true, false, false, false, false, false, null);
        given(biosService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(java.util.List.of(
                new com.example.serverprovision.management.bios.dto.response.BoardWithBiosListResponse(
                        3L, com.example.serverprovision.management.board.enums.Vendor.GIGABYTE, "Gigabyte", "MS73-HB1",
                        false, null, java.util.List.of(blocked, free))));

        String html = mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        org.assertj.core.api.Assertions.assertThat(html).contains("data-tooltip=\"" + reason + "\"");
        org.assertj.core.api.Assertions.assertThat(html)
                .containsPattern("(?s)<button type=\"submit\" class=\"n-btn n-btn-danger\"\\s+disabled=\"disabled\">영구 삭제</button>");
        // 참조가 없는 펌웨어의 버튼은 열려 있고 사유 속성이 없다
        org.assertj.core.api.Assertions.assertThat(html)
                .containsPattern("(?s)<button type=\"submit\" class=\"n-btn n-btn-danger\"\\s*>영구 삭제</button>");
    }

    // S8-3 — '삭제된 항목 포함' 은 조회 띠 폼 필드다(토글 스크립트 폐기) · inline onchange 부재 회귀.
    @Test
    @DisplayName("GET /management/bios — '삭제된 항목 포함' 이 조회 띠 폼 필드 + 토글 스크립트 · inline onchange 부재")
    void renders_includeDeleted_asListQueryField() throws Exception {
        given(biosService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of());

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"includeDeleted\"")))
                .andExpect(content().string(containsString("data-list-query")))
                .andExpect(content().string(not(containsString("include-deleted-toggle"))))
                .andExpect(content().string(not(containsString("onchange=\"window.location"))));
    }

    // S5-5 — 외부 우상단 + 신규 BIOS 등록 버튼이 보이는지 확인.
    @Test
    @DisplayName("GET /management/bios — 외부 우상단 '+ BIOS 등록' 버튼 노출")
    void renders_external_register_button() throws Exception {
        given(biosService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of());

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"n-btn n-btn-primary\">+ BIOS 등록")));
    }

    // S5-5 — boardId 없는 /new 진입점이 메인보드 선택 dropdown 을 노출.
    @Test
    @DisplayName("GET /management/bios/new — boardId 없는 진입 → 메인보드 선택 dropdown")
    void renders_new_without_boardId() throws Exception {
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of());

        mvc.perform(get("/management/bios/new"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-bios-board-redirect")));
    }

    // S5-6-1 — purge form 에 typed-name expected value 부재 + 자원 식별 마커만 존재.
    @Test
    @DisplayName("GET /management/bios — purge form 에 data-typed-name 부재 + data-resource-type/id 존재")
    void form_no_longer_exposes_typed_name() throws Exception {
        // purge form 은 isDeleted=true 분기에서만 렌더 (휴지통 모드).
        var bios = new com.example.serverprovision.management.bios.dto.response.BiosResponse(
                7L, 3L,
                "R23_MS73-HB1_Uni", "R23",
                "/opt/bios/gigabyte/ms73-hb1/r23", "flash.nsh",
                "hash-stub",
                0, 0L,
                null,
                com.example.serverprovision.global.marker.IntegrityStatus.NOT_VERIFIED,
                false, true, false, false, false, false, false, null);
        var boardWithBios = new com.example.serverprovision.management.bios.dto.response.BoardWithBiosListResponse(
                3L, com.example.serverprovision.management.board.enums.Vendor.GIGABYTE,
                "Gigabyte", "MS73-HB1", false,
                null,   // E2-1-a latestBiosId — 이 흐름과 무관
                java.util.List.of(bios));
        given(biosService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(java.util.List.of(boardWithBios));

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("data-typed-name"))))
                .andExpect(content().string(containsString("data-resource-type=\"BIOS_BUNDLE\"")))
                .andExpect(content().string(containsString("data-resource-id=\"7\"")));
    }

    // S5-5 — /{boardId}/new 에 X-Requested-With 헤더 동봉 시 formCard fragment 만 반환 (nav / page-header 부재).
    @Test
    @DisplayName("GET /management/bios/{boardId}/new (XHR) — formCard fragment 만 반환, nav 부재")
    void renders_form_fragment_for_ajax_request() throws Exception {
        var board = new com.example.serverprovision.management.board.dto.response.BoardModelResponse(
                3L, com.example.serverprovision.management.board.enums.Vendor.GIGABYTE, "MS73-HB1",
                "desc", true, false, false,
                com.example.serverprovision.global.lifecycle.LifecycleStage.ACTIVE, null);
        given(boardModelService.findById(3L)).willReturn(board);

        mvc.perform(get("/management/bios/3/new").header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"biosForm\"")))
                .andExpect(content().string(not(containsString("navbar"))));
    }
}
