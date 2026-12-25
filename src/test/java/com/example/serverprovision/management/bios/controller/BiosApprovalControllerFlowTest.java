package com.example.serverprovision.management.bios.controller;

import org.springframework.orm.ObjectOptimisticLockingFailureException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosTemplateFirmwareRejectedException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.management.bios.enums.BiosApprovalTemplateRelation;
import com.example.serverprovision.management.bios.dto.request.BiosApprovalTemplatePickerRequest;
import com.example.serverprovision.management.bios.dto.response.BiosRevokeConfirmResponse;
import com.example.serverprovision.management.bios.dto.response.BiosApproveConfirmResponse;
import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse.Row;
import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse;
import com.example.serverprovision.management.bios.service.approval.BiosApprovalConfirmQueryService;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.bios.exception.BiosFirmwareApprovalRejectedException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.service.approval.BiosFirmwareApprovalService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.mockito.Mockito.never;
import static org.mockito.BDDMockito.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** BIOS 펌웨어 승인과 승인 취소의 HTTP 계층(302, 403, 404, 409). 서비스까지만 대역을 쓰고 advice 매핑은 실제로 지난다. */
@WebMvcTest(controllers = BiosApprovalController.class)
class BiosApprovalControllerFlowTest {

    private static final String APPROVE = "/management/bios/5/bios/7/approval/approve";
    private static final String REVOKE = "/management/bios/5/bios/7/approval/revoke";

    @Autowired MockMvc mvc;
    @MockitoBean BiosFirmwareApprovalService approvalService;
    @MockitoBean BiosApprovalConfirmQueryService confirmQueryService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @Test
    @WithMockUser(username = "root", roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인과 승인 취소 302: 그 펌웨어를 고른 목록으로 돌아가고, 서비스에 등급과 사용자 이름을 넘긴다")
    void approveAndRevoke() throws Exception {
        mvc.perform(post(APPROVE))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/management/bios?selectId=7"))
                .andExpect(flash().attribute("flashMessage", "승인했습니다."));
        verify(approvalService).approve(eq(5L), eq(7L), eq(List.of()), eq(Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER)), eq("root"));

        mvc.perform(post(REVOKE))
                .andExpect(redirectedUrl("/management/bios?selectId=7"))
                .andExpect(flash().attribute("flashMessage", "승인을 취소했습니다."));
        verify(approvalService).revoke(eq(5L), eq(7L), any(), eq("root"));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("403: 관리자 등급의 승인과 승인 취소. 이 경로는 펌웨어 수정의 경로 가드에서 빠져 있어 승인의 사유로 답한다")
    void forbidden() throws Exception {
        willThrow(new BiosAccessDeniedException(BiosAction.APPROVAL_CHANGE)).given(approvalService).approve(eq(5L), eq(7L), any(), any(), any());
        willThrow(new BiosAccessDeniedException(BiosAction.APPROVAL_CHANGE)).given(approvalService).revoke(eq(5L), eq(7L), any(), any());

        mvc.perform(post(APPROVE).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("승인은 최고 관리자만 할 수 있습니다.")));
        mvc.perform(post(REVOKE).accept(MediaType.APPLICATION_JSON)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("사용자 등급의 요청도 경로 가드에 걸리지 않고 서비스까지 간다(판정은 승인 서비스 한 곳)")
    void userReachesService() throws Exception {
        willThrow(new BiosAccessDeniedException(BiosAction.APPROVAL_CHANGE)).given(approvalService).approve(eq(5L), eq(7L), any(), any(), any());

        mvc.perform(post(APPROVE).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("승인은 최고 관리자만 할 수 있습니다.")));
        verify(approvalService).approve(eq(5L), eq(7L), any(), eq(Set.of(Role.USER)), any());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("404: 없는 펌웨어와 다른 보드의 펌웨어를 가리키는 주소")
    void notFound() throws Exception {
        willThrow(new BiosNotFoundException(5L, 7L)).given(approvalService).approve(eq(5L), eq(7L), any(), any(), any());
        willThrow(new BiosNotFoundException(5L, 7L)).given(approvalService).revoke(eq(5L), eq(7L), any(), any());

        mvc.perform(post(APPROVE).accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
        mvc.perform(post(REVOKE).accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("409: 승인 전제 다섯(이미 승인, 휴지통, 비활성, 자료 없음, 자료를 읽을 수 없음)과 미검증 펌웨어의 승인 취소. 본문이 화면 사유와 같다")
    void conflicts() throws Exception {
        for (BiosFirmwareApprovalBlock block : new BiosFirmwareApprovalBlock[]{BiosFirmwareApprovalBlock.ALREADY_APPROVED,
                BiosFirmwareApprovalBlock.TRASHED, BiosFirmwareApprovalBlock.DISABLED, BiosFirmwareApprovalBlock.MATERIALS_MISSING,
                BiosFirmwareApprovalBlock.MATERIALS_STALE, BiosFirmwareApprovalBlock.MATERIALS_UNREADABLE}) {
            willThrow(new BiosFirmwareApprovalRejectedException(block)).given(approvalService).approve(eq(5L), eq(7L), any(), any(), any());
            mvc.perform(post(APPROVE).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isConflict())
                    .andExpect(content().string(containsString(block.message())));
        }
        willThrow(new BiosFirmwareApprovalRejectedException(BiosFirmwareApprovalBlock.NOT_APPROVED))
                .given(approvalService).revoke(eq(5L), eq(7L), any(), any());
        mvc.perform(post(REVOKE).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("승인된 펌웨어만 승인을 취소할 수 있습니다.")));
    }
    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("409: BIOS 자료 수집이 쓰고 있는 펌웨어의 승인과 승인 취소. 본문에 그 사유가 실린다")
    void firmwareInUse() throws Exception {
        willThrow(new com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException(
                "이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."))
                .given(approvalService).approve(eq(5L), eq(7L), any(), any(), any());
        willThrow(new com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException(
                "이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."))
                .given(approvalService).revoke(eq(5L), eq(7L), any(), any());

        mvc.perform(post(APPROVE).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message")
                        .value("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));
        mvc.perform(post(REVOKE).accept(MediaType.APPLICATION_JSON)).andExpect(status().isConflict());
    }


    /* ─────────────────────────── 확인 창과 호환 추가(S25-6) ─────────────────────────── */

    private static final String APPROVE_CONFIRM = APPROVE + "/confirm";
    private static final String REVOKE_CONFIRM = REVOKE + "/confirm";

    private static Row row(long id, String name, BiosApprovalTemplateRelation relation, int mismatches, long definitions,
                           String... mismatchedCompatibles) {
        return new Row(id, name, relation, mismatches, definitions, List.of(mismatchedCompatibles),
                "/provisioning/bios-setting/" + id + "/copy");
    }

    private String fragment(String url) throws Exception {
        return mvc.perform(get(url).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static BiosApproveConfirmResponse confirmOf(String targetWarning, String targetNotice,
                                                        BiosApprovalTemplateImpactResponse templates) {
        return new BiosApproveConfirmResponse("MS73-HB1", "F47", null, targetWarning, targetNotice, templates, templates.rows());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인 창 200: 검색칸, 상태 조건, 묶음이 둘인 조회 표가 실린다. 어느 줄도 체크돼 있지 않고 고를 수 있는 줄만 표지를 단다")
    void approveConfirm_rendersRows() throws Exception {
        given(confirmQueryService.approveConfirm(eq(5L), eq(7L), any(), any())).willReturn(confirmOf(
                "승인하면 굽기 목표가 바뀝니다.", null,
                new BiosApprovalTemplateImpactResponse(true, List.of(
                        row(12L, "맞는 템플릿", BiosApprovalTemplateRelation.ADDABLE, 0, 3, "F44"),
                        row(13L, "맞지 않는 템플릿", BiosApprovalTemplateRelation.MISMATCHED, 2, 1),
                        row(14L, "이미 호환", BiosApprovalTemplateRelation.COMPATIBLE, 1, 0),
                        row(15L, "기준", BiosApprovalTemplateRelation.BASE, 0, 0)))));

        String body = fragment(APPROVE_CONFIRM);

        assertThat(body).contains("data-modal-active").contains("BIOS 펌웨어 승인").contains("MS73-HB1 BIOS F47");
        assertThat(body).contains("<div class=\"n-alert n-alert-warning\">승인하면 굽기 목표가 바뀝니다.</div>");
        assertThat(body).contains("고른 BIOS 세팅 템플릿에 이 펌웨어를 호환 펌웨어로 추가합니다.");
        // 바깥의 어두운 자리로는 닫히지 않는다. 고르던 것이 클릭 한 번에 사라지지 않게 한다
        assertThat(body).contains("<div class=\"cm-backdrop\"></div>");
        // 검색칸과 조건 창. 상태 칩 다섯이 표의 순서대로 선다
        assertThat(body).contains("data-approval-picker").contains("data-picker-q").contains("id=\"approvalTemplateFilter\"");
        assertThat(body).containsPattern("(?s)value=\"ADDABLE\".*추가 가능.*value=\"MISMATCHED\".*불일치.*value=\"UNJUDGED\".*대조 불가"
                + ".*value=\"COMPATIBLE\".*호환.*value=\"BASE\".*기준");
        // 표의 묶음 둘. 위 묶음은 비어 있고(스크립트가 채운다) 아래 묶음에 줄 넷이 있다
        assertThat(body).containsPattern("(?s)data-picker-chosen.*data-picker-chosen-count data-template=\"고른 템플릿 \\{n\\}개\".*data-picker-clear"
                + ".*고른 템플릿이 없습니다\\..*검색 결과</th>.*data-picker-results.*data-picker-all-chosen");
        assertThat(body).doesNotContain("checked=\"checked\"");
        // 고를 수 있는 줄: 표지가 있고 체크 칸이 열려 있다. Q72 의 표시가 주의로 붙는다
        assertThat(body).containsPattern("<tr(?=[^>]*data-picker-id=\"12\")(?=[^>]*data-picker-selectable=\"true\")(?![^>]*n-lookup-row-disabled)");
        assertThat(body).containsPattern("(?s)data-picker-id=\"12\".*?<input type=\"checkbox\" data-picker-check>\\s*<span>맞는 템플릿</span>"
                + ".*?n-badge-green\">추가 가능</span>.*?<td>3</td>");
        assertThat(body).contains("<span class=\"n-option-desc n-hint-warn\">맞지 않는 호환 펌웨어(F44)가 있습니다.</span>");
        // 맞지 않는 줄: 표지가 없고 체크 칸이 막혀 있다. 사유가 진한 글자다. 복제 화면은 새 탭으로 연다. 안내 문장은 한 번이다
        assertThat(body).containsPattern("<tr(?=[^>]*data-picker-id=\"13\")(?=[^>]*n-lookup-row-disabled)(?![^>]*data-picker-selectable)");
        assertThat(body).containsPattern("(?s)data-picker-id=\"13\".*?data-picker-check disabled=\"disabled\".*?n-badge-orange\">불일치</span>");
        assertThat(body).contains("<span class=\"n-option-reason\">값 2건이 맞지 않습니다.</span>")
                .contains("href=\"/provisioning/bios-setting/13/copy\" target=\"_blank\"");
        assertThat(body.split("맞지 않는 템플릿은 승인한 뒤 이 펌웨어를 기준으로 복제할 수 있습니다.", -1)).hasSize(2);
        // 이미 호환이거나 기준인 줄: 체크 없이 막혀 있고 배지가 사정을 말한다. 값이 맞지 않으면 주의가 붙는다
        assertThat(body).containsPattern("<tr(?=[^>]*data-picker-id=\"14\")(?![^>]*data-picker-selectable)");
        assertThat(body).contains("n-badge-teal\">호환</span>").contains("n-badge-gray\">기준</span>")
                .contains("<span class=\"n-option-desc n-hint-warn\">값 1건이 이 펌웨어와 맞지 않습니다.</span>")
                .doesNotContain("이미 호환 펌웨어입니다.").doesNotContain("이 펌웨어가 기준입니다.");
        assertThat(body).containsPattern("data-modal-confirm(?![^>]*disabled)[^>]*>승인</button>");
        ArgumentCaptor<BiosApprovalTemplatePickerRequest> request = ArgumentCaptor.forClass(BiosApprovalTemplatePickerRequest.class);
        verify(confirmQueryService).approveConfirm(eq(5L), eq(7L), request.capture(), eq(Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER)));
        assertThat(request.getValue()).isEqualTo(BiosApprovalTemplatePickerRequest.none());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인 창 200: 창 안에서 다시 검색하면 이름과 상태가 서비스에 닿는다. 표는 조건에 맞는 줄만, 문장은 템플릿 전부로 정한다")
    void approveConfirm_conditions() throws Exception {
        BiosApprovalTemplateImpactResponse all = new BiosApprovalTemplateImpactResponse(true, List.of(
                row(12L, "표준", BiosApprovalTemplateRelation.ADDABLE, 0, 3),
                row(13L, "성능", BiosApprovalTemplateRelation.MISMATCHED, 2, 1)));
        given(confirmQueryService.approveConfirm(eq(5L), eq(7L), any(), any())).willReturn(new BiosApproveConfirmResponse(
                "MS73-HB1", "F47", null, null, null, all, List.of()));

        String body = mvc.perform(get(APPROVE_CONFIRM).param("q", " 없는 이름 ").param("relations", "ADDABLE", "BASE")
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        ArgumentCaptor<BiosApprovalTemplatePickerRequest> request = ArgumentCaptor.forClass(BiosApprovalTemplatePickerRequest.class);
        verify(confirmQueryService).approveConfirm(eq(5L), eq(7L), request.capture(), any());
        assertThat(request.getValue().q()).isEqualTo("없는 이름");
        assertThat(request.getValue().relations())
                .containsExactlyInAnyOrder(BiosApprovalTemplateRelation.ADDABLE, BiosApprovalTemplateRelation.BASE);
        // 조건에 맞는 줄이 없어도 검색 줄과 표는 남고, 더한다는 말과 복제 안내는 템플릿 전부로 정해 그대로 보인다
        assertThat(body).contains("data-picker-q").contains("검색 결과가 없습니다.")
                .contains("고른 BIOS 세팅 템플릿에 이 펌웨어를 호환 펌웨어로 추가합니다.")
                .contains("맞지 않는 템플릿은 승인한 뒤 이 펌웨어를 기준으로 복제할 수 있습니다.")
                .doesNotContain("data-picker-id=");
        assertThat(body).containsPattern("value=\"ADDABLE\"[^>]*checked=\"checked\"").containsPattern("value=\"BASE\"[^>]*checked=\"checked\"")
                .doesNotContainPattern("value=\"MISMATCHED\"[^>]*checked");
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인 창 400: 없는 상태 이름")
    void approveConfirm_badCondition() throws Exception {
        mvc.perform(get(APPROVE_CONFIRM).param("relations", "NOPE").accept(MediaType.TEXT_HTML)).andExpect(status().isBadRequest());
        verify(confirmQueryService, never()).approveConfirm(any(), any(), any(), any());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인 창 200: 굽기 목표가 바뀌지 않으면 안내 한 줄이고, 템플릿이 없으면 그 문장을, 자료를 읽을 수 없으면 주의를 보인다")
    void approveConfirm_variants() throws Exception {
        given(confirmQueryService.approveConfirm(eq(5L), eq(7L), any(), any())).willReturn(confirmOf(
                null, "승인해도 굽기 목표는 바뀌지 않습니다. 지금 굽기 목표는 F47 버전입니다.",
                BiosApprovalTemplateImpactResponse.none()));
        String noTemplates = fragment(APPROVE_CONFIRM);
        assertThat(noTemplates).contains("<p class=\"cm-message\">승인해도 굽기 목표는 바뀌지 않습니다. 지금 굽기 목표는 F47 버전입니다.</p>")
                .contains("이 메인보드에는 BIOS 세팅 템플릿이 없습니다.")
                .doesNotContain("n-alert-warning").doesNotContain("n-picker-body").doesNotContain("data-picker-q");

        given(confirmQueryService.approveConfirm(eq(5L), eq(7L), any(), any())).willReturn(confirmOf(null, null,
                new BiosApprovalTemplateImpactResponse(false, List.of(
                        row(12L, "표준", BiosApprovalTemplateRelation.UNJUDGED, 0, 2)))));
        String unreadable = fragment(APPROVE_CONFIRM);
        assertThat(unreadable).contains("이 펌웨어의 BIOS 자료를 읽을 수 없어 템플릿과 대 보지 못했습니다.")
                .contains("n-badge-orange\">대조 불가</span>")
                .doesNotContain("고른 BIOS 세팅 템플릿에 이 펌웨어를 호환 펌웨어로 추가합니다.")
                .doesNotContain("data-picker-selectable");
        assertThat(unreadable).containsPattern("(?s)data-picker-id=\"12\".*?data-picker-check disabled=\"disabled\"");

        // 고를 수 있는 줄이 하나도 없으면(모두 맞지 않거나 이미 선언돼 있다) 더한다는 문장을 보이지 않는다
        given(confirmQueryService.approveConfirm(eq(5L), eq(7L), any(), any())).willReturn(confirmOf(null, null,
                new BiosApprovalTemplateImpactResponse(true, List.of(
                        row(13L, "맞지 않는 템플릿", BiosApprovalTemplateRelation.MISMATCHED, 2, 1),
                        row(15L, "기준", BiosApprovalTemplateRelation.BASE, 0, 0)))));
        assertThat(fragment(APPROVE_CONFIRM)).contains("n-picker-body")
                .doesNotContain("고른 BIOS 세팅 템플릿에 이 펌웨어를 호환 펌웨어로 추가합니다.");
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("확인 창 200: 창을 여는 사이 막혔으면 사유만 보이고 확인 버튼이 막혀 있다")
    void confirm_blocked() throws Exception {
        given(confirmQueryService.approveConfirm(eq(5L), eq(7L), any(), any()))
                .willReturn(BiosApproveConfirmResponse.blocked("MS73-HB1", "F47", "이미 승인된 펌웨어입니다."));
        String approve = fragment(APPROVE_CONFIRM);
        assertThat(approve).contains("<p class=\"cm-message\">이미 승인된 펌웨어입니다.</p>")
                .doesNotContain("n-picker-body").doesNotContain("n-alert");
        assertThat(approve).containsPattern("data-modal-confirm[^>]*disabled=\"disabled\"[^>]*>승인</button>");

        given(confirmQueryService.revokeConfirm(eq(5L), eq(7L), any()))
                .willReturn(BiosRevokeConfirmResponse.blocked("MS73-HB1", "F47", "승인된 펌웨어만 승인을 취소할 수 있습니다."));
        String revoke = fragment(REVOKE_CONFIRM);
        assertThat(revoke).contains("승인된 펌웨어만 승인을 취소할 수 있습니다.").doesNotContain("n-alert");
        assertThat(revoke).containsPattern("data-modal-confirm[^>]*disabled=\"disabled\"[^>]*>승인 취소</button>");
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인 취소 창 200: 영향이 주의 판 하나 안의 목록으로 실린다. 기대는 것이 없으면 보통 글자 한 줄이다")
    void revokeConfirm_rendersWarnings() throws Exception {
        given(confirmQueryService.revokeConfirm(eq(5L), eq(7L), any())).willReturn(new BiosRevokeConfirmResponse(
                "MS73-HB1", "F47", null, List.of("굽기 목표가 바뀝니다.", "기준인 템플릿 1개는 수정할 수 없게 됩니다.")));
        String body = fragment(REVOKE_CONFIRM);
        assertThat(body).contains("data-modal-active").contains("BIOS 펌웨어 승인 취소").contains("MS73-HB1 BIOS F47");
        assertThat(body).contains("<ul class=\"n-alert-list\">").contains("<li>굽기 목표가 바뀝니다.</li>")
                .contains("<li>기준인 템플릿 1개는 수정할 수 없게 됩니다.</li>");
        assertThat(body.split("n-alert n-alert-warning", -1)).hasSize(2);
        assertThat(body).containsPattern("class=\"n-btn n-btn-outline\" data-modal-confirm(?![^>]*disabled)[^>]*>승인 취소</button>");

        given(confirmQueryService.revokeConfirm(eq(5L), eq(7L), any()))
                .willReturn(new BiosRevokeConfirmResponse("MS73-HB1", "F47", null, List.of()));
        assertThat(fragment(REVOKE_CONFIRM))
                .contains("<p class=\"cm-message\">이 펌웨어에 기대는 BIOS 세팅 템플릿과 세팅 정의서가 없습니다.</p>")
                .doesNotContain("n-alert");
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("확인 창 403 과 404: 최고 관리자가 아니면 403, 없는 펌웨어는 404 다")
    void confirm_forbiddenAndNotFound() throws Exception {
        given(confirmQueryService.approveConfirm(eq(5L), eq(7L), any(), any())).willThrow(new BiosAccessDeniedException(BiosAction.APPROVAL_CHANGE));
        given(confirmQueryService.revokeConfirm(eq(5L), eq(7L), any())).willThrow(new BiosNotFoundException(5L, 7L));

        mvc.perform(get(APPROVE_CONFIRM).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("승인은 최고 관리자만 할 수 있습니다.")));
        mvc.perform(get(REVOKE_CONFIRM).accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "root", roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인 302: 고른 템플릿이 서비스에 닿고, 더한 수가 알림에 실린다")
    void approveWithTemplates() throws Exception {
        given(approvalService.approve(eq(5L), eq(7L), eq(List.of(12L, 15L)), any(), eq("root"))).willReturn(2);

        mvc.perform(post(APPROVE).param("templateIds", "12", "15"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/management/bios?selectId=7"))
                .andExpect(flash().attribute("flashMessage", "승인했습니다. BIOS 세팅 템플릿 2개에 호환 펌웨어로 추가했습니다."));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인 409 와 404: 창을 연 뒤 값이 바뀐 템플릿은 409 와 그 문장, 없는 템플릿은 404, 같은 순간의 다른 저장에 지면 409 다")
    void approveTemplateRejections() throws Exception {
        willThrow(BiosTemplateFirmwareRejectedException.changedSinceConfirm("성능"))
                .given(approvalService).approve(eq(5L), eq(7L), eq(List.of(12L)), any(), any());
        mvc.perform(post(APPROVE).param("templateIds", "12").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString(
                        "BIOS 세팅 템플릿(성능)의 값이 이 펌웨어와 맞지 않게 바뀌었습니다. 승인 창을 다시 열어야 합니다.")));

        willThrow(BiosTemplateFirmwareRejectedException.unreadableMaterials())
                .given(approvalService).approve(eq(5L), eq(7L), eq(List.of(13L)), any(), any());
        mvc.perform(post(APPROVE).param("templateIds", "13").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("BIOS 자료를 읽을 수 없어 호환 펌웨어로 추가할 수 없습니다.")));

        willThrow(new BiosSettingTemplateNotFoundException(99L))
                .given(approvalService).approve(eq(5L), eq(7L), eq(List.of(99L)), any(), any());
        mvc.perform(post(APPROVE).param("templateIds", "99").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());

        willThrow(new ObjectOptimisticLockingFailureException("BiosSettingTemplate", 12L))
                .given(approvalService).approve(eq(5L), eq(7L), eq(List.of(14L)), any(), any());
        mvc.perform(post(APPROVE).param("templateIds", "14").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인 400: 템플릿 id 의 꼴이 틀리면 서비스에 닿지 않는다")
    void approveMalformedTemplateIds() throws Exception {
        mvc.perform(post(APPROVE).param("templateIds", "abc").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        verify(approvalService, never()).approve(any(), any(), any(), any(), any());
    }
}
