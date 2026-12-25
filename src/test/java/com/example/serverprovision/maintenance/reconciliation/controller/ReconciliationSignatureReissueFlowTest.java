package com.example.serverprovision.maintenance.reconciliation.controller;

import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.orphan.service.OrphanQuarantineService;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.maintenance.reconciliation.dto.response.DriftResponse;
import com.example.serverprovision.maintenance.reconciliation.dto.response.DriftTimelineResponse;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftAction;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftStatus;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftAccessDeniedException;
import com.example.serverprovision.maintenance.reconciliation.service.DriftBulkApplyService;
import com.example.serverprovision.maintenance.reconciliation.service.DuplicateResolveService;
import com.example.serverprovision.maintenance.reconciliation.service.HashAcceptService;
import com.example.serverprovision.maintenance.reconciliation.service.PathReconciliationService;
import com.example.serverprovision.maintenance.reconciliation.service.ReconciliationScheduler;
import com.example.serverprovision.maintenance.reconciliation.service.recheck.DriftRecheckService;
import com.example.serverprovision.maintenance.reconciliation.vo.ScanCoverage;
import com.example.serverprovision.provisioning.usage.ResourceUsageLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 마커 서명 재발급의 HTTP 계층(HF67). 전체 재발급과 마커 서명 불일치의 [해결] 이 등급을 서비스에 넘기는지, 403 이 사유와 함께 나가는지,
 * 등급이 모자란 화면에서 두 버튼이 비활성과 사유로 그려지는지를 본다. 서비스까지만 대역을 쓰고 advice 매핑은 실제로 지난다.
 */
@WebMvcTest(controllers = {ReconciliationRestController.class, ReconciliationController.class})
class ReconciliationSignatureReissueFlowTest {

    private static final String REISSUE_ALL = "/maintenance/reconciliation/reissue-all-markers";
    private static final String APPLY = "/maintenance/reconciliation/drifts/1/apply";
    private static final String DENIED = "마커 서명 재발급은 최고 관리자만 할 수 있습니다.";
    private static final Instant NOW = Instant.parse("2026-12-24T05:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean PathReconciliationService reconciliationService;
    @MockitoBean HashAcceptService hashAcceptService;
    @MockitoBean DriftRecheckService driftRecheckService;
    @MockitoBean DuplicateResolveService duplicateResolveService;
    @MockitoBean OrphanQuarantineService orphanQuarantineService;
    @MockitoBean ReconciliationScheduler scheduler;
    @MockitoBean DriftBulkApplyService bulkApplyService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static DriftResponse drift(long id, DriftKind kind) {
        return new DriftResponse(id, ResourceType.BIOS_BUNDLE, 42L, "MS04-CE0 F29",
                kind, "/fw/f29", "/fw/f29-moved",
                NOW, NOW, 1, DriftStatus.OPEN, null, null, null, null, null, null, "상세",
                ResourceUsageLevel.NONE, null);
    }

    private void givenList(DriftResponse... drifts) {
        given(reconciliationService.latestReport()).willReturn(Optional.empty());
        given(reconciliationService.openDriftCount()).willReturn((long) drifts.length);
        given(reconciliationService.openDrifts()).willReturn(List.of(drifts));
        given(reconciliationService.isResolutionEnabled()).willReturn(true);
        given(reconciliationService.scanCoverage()).willReturn(new ScanCoverage(true, NOW));
    }

    // ==== 전체 재발급 ====================================================

    @Test
    @WithMockUser(username = "root", roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("200: 최고 관리자의 전체 재발급은 등급을 서비스에 넘기고 작업 번호를 돌려준다")
    void reissueAll_passesRoles() throws Exception {
        given(reconciliationService.triggerReissueAllSignatures(any())).willReturn("job-9");

        mvc.perform(post(REISSUE_ALL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").value("job-9"));
        verify(reconciliationService).triggerReissueAllSignatures(Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER));
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "USER"})
    @DisplayName("403: 관리자 등급의 전체 재발급 요청은 사유 문장과 함께 거절된다")
    void reissueAll_forbiddenForAdmin() throws Exception {
        willThrow(new DriftAccessDeniedException(DriftAction.REISSUE_SIGNATURE))
                .given(reconciliationService).triggerReissueAllSignatures(any());

        mvc.perform(post(REISSUE_ALL).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString(DENIED)));
        verify(reconciliationService).triggerReissueAllSignatures(Set.of(Role.ADMIN, Role.USER));
    }

    // ==== 한 자원의 [해결] ====================================================

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "USER"})
    @DisplayName("403: 관리자 등급이 마커 서명 불일치의 [해결] 을 직접 보내면 사유 문장과 함께 거절된다")
    void apply_forbiddenForAdmin() throws Exception {
        willThrow(new DriftAccessDeniedException(DriftAction.REISSUE_SIGNATURE))
                .given(reconciliationService).applyAs(eq(1L), any());

        mvc.perform(post(APPLY).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString(DENIED)));
        verify(reconciliationService).applyAs(1L, Set.of(Role.ADMIN, Role.USER));
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "USER"})
    @DisplayName("[전체 해결]: 대상 선별과 처리 모두에 요청한 사람의 등급을 넘긴다")
    void applyAll_passesRoles() throws Exception {
        Set<Role> admin = Set.of(Role.ADMIN, Role.USER);
        given(bulkApplyService.openTargets(admin)).willReturn(List.of(2L));

        mvc.perform(post("/maintenance/reconciliation/drifts/apply-all")).andExpect(status().isOk());

        verify(bulkApplyService).applyAll(List.of(2L), admin);
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "USER"})
    @DisplayName("회차의 [전체 해결]: 대상 선별과 처리 모두에 요청한 사람의 등급을 넘긴다")
    void applyAllInReport_passesRoles() throws Exception {
        Set<Role> admin = Set.of(Role.ADMIN, Role.USER);
        given(bulkApplyService.targetsInReport(7L, admin)).willReturn(List.of(2L));

        mvc.perform(post("/maintenance/reconciliation/reports/7/apply-all")).andExpect(status().isOk());

        verify(bulkApplyService).applyAll(List.of(2L), admin);
    }

    // ==== 화면의 1차 차단 ====================================================

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("상세: 등급이 모자라면 마커 서명 불일치의 [해결] 이 비활성이고 사유가 곁에 실린다. 최고 관리자에게는 열려 있다")
    void detail_disablesReissueWithReason() throws Exception {
        given(reconciliationService.drift(1L)).willReturn(drift(1L, DriftKind.SIGNATURE_INVALID));
        given(reconciliationService.timelineOf(1L)).willReturn(new DriftTimelineResponse(List.of(), 0));
        given(reconciliationService.isResolutionEnabled()).willReturn(true);

        mvc.perform(get("/maintenance/reconciliation/drifts/1"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"" + DENIED + "\"")))
                .andExpect(content().string(containsString("disabled=\"disabled\">해결</button>")));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("목록: 등급이 모자라면 마커 서명 불일치의 [해결] 과 관리 도구의 재발급 버튼이 비활성이고 사유가 곁에 실린다. 다른 종류의 [해결] 은 열려 있다")
    void list_disablesReissueWithReason() throws Exception {
        givenList(drift(1L, DriftKind.SIGNATURE_INVALID), drift(2L, DriftKind.PATH_DRIFT));

        String body = mvc.perform(get("/maintenance/reconciliation"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // 행의 [해결] 은 말풍선으로, 관리 도구의 버튼은 곁 글자로 사유를 보인다(버튼이 판 끝에 있어 말풍선이 잘린다).
        assertThat(body.split("data-tooltip=\"" + DENIED + "\"", -1)).hasSize(2);
        assertThat(body.split("disabled=\"disabled\">해결</button>", -1)).hasSize(2);
        assertThat(body).contains("<p class=\"n-hint n-hint-warn\">" + DENIED + "</p>");
        assertThat(body).containsPattern("id=\"reissueBtn\"[^>]*disabled=\"disabled\"");
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("목록: 최고 관리자에게는 두 버튼이 열려 있고 등급 사유가 없다")
    void list_enablesReissueForSuperAdmin() throws Exception {
        givenList(drift(1L, DriftKind.SIGNATURE_INVALID));

        mvc.perform(get("/maintenance/reconciliation"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(DENIED))))
                .andExpect(content().string(not(containsString("disabled=\"disabled\">해결</button>"))))
                .andExpect(content().string(not(containsString("n-hint-warn"))))
                .andExpect(content().string(containsString("id=\"reissueBtn\"")));
    }
}
