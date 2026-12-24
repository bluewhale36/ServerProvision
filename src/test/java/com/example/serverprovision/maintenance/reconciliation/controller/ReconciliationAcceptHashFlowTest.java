package com.example.serverprovision.maintenance.reconciliation.controller;

import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.orphan.service.OrphanQuarantineService;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.maintenance.reconciliation.dto.response.AcceptConfirmResponse;
import com.example.serverprovision.maintenance.reconciliation.dto.response.DriftResponse;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftAction;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftStatus;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftAccessDeniedException;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftNotFoundException;
import com.example.serverprovision.maintenance.reconciliation.exception.DriftResolutionNotAllowedException;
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
 * 내용 변경 수용의 HTTP 계층(HF67). 수용 요청과 확인 창 조각의 200, 403, 404, 409 와,
 * 등급이 모자란 화면에서 [해결] 이 비활성과 사유로 그려지는지를 본다. 서비스까지만 대역을 쓰고 advice 매핑은 실제로 지난다.
 */
@WebMvcTest(controllers = {ReconciliationRestController.class, ReconciliationController.class})
class ReconciliationAcceptHashFlowTest {

    private static final String ACCEPT = "/maintenance/reconciliation/drifts/1/accept-hash";
    private static final String CONFIRM = "/maintenance/reconciliation/drifts/1/accept-hash/confirm";
    private static final String DENIED = "내용 변경 수용은 최고 관리자만 할 수 있습니다.";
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

    private DriftResponse hashMismatch() {
        return new DriftResponse(1L, ResourceType.BIOS_BUNDLE, 42L, "MS04-CE0 F29",
                DriftKind.HASH_MISMATCH, "/fw/f29", null,
                NOW, NOW, 1, DriftStatus.OPEN, null, null, null, null, null, null, "지문 불일치",
                ResourceUsageLevel.NONE, null);
    }

    private void givenList() {
        given(reconciliationService.latestReport()).willReturn(Optional.empty());
        given(reconciliationService.openDriftCount()).willReturn(1L);
        given(reconciliationService.openDrifts()).willReturn(List.of(hashMismatch()));
        given(reconciliationService.isResolutionEnabled()).willReturn(true);
        given(reconciliationService.scanCoverage()).willReturn(new ScanCoverage(true, NOW));
    }

    // ==== 수용 요청 ====================================================

    @Test
    @WithMockUser(username = "root", roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("200: 최고 관리자의 수용은 요청한 계정과 등급을 서비스에 넘기고 작업 번호를 돌려준다")
    void accept_passesActorAndRoles() throws Exception {
        given(hashAcceptService.triggerAccept(eq(1L), eq("MS04-CE0 F29"), any(), any())).willReturn("job-77");

        mvc.perform(post(ACCEPT).param("typedName", "MS04-CE0 F29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").value("job-77"));
        verify(hashAcceptService).triggerAccept(1L, "MS04-CE0 F29",
                Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER), "root");
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "USER"})
    @DisplayName("403: 관리자 등급의 수용 요청은 사유 문장과 함께 거절된다")
    void accept_forbiddenForAdmin() throws Exception {
        willThrow(new DriftAccessDeniedException(DriftAction.ACCEPT_CONTENT))
                .given(hashAcceptService).triggerAccept(eq(1L), any(), any(), any());

        mvc.perform(post(ACCEPT).param("typedName", "MS04-CE0 F29").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString(DENIED)));
        verify(hashAcceptService).triggerAccept(1L, "MS04-CE0 F29", Set.of(Role.ADMIN, Role.USER), "admin");
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("404, 409, 400: 없는 드리프트, 상태가 바뀐 드리프트, 자원명 누락")
    void accept_notFoundConflictBadRequest() throws Exception {
        willThrow(new DriftNotFoundException(1L)).given(hashAcceptService).triggerAccept(eq(1L), eq("a"), any(), any());
        willThrow(DriftResolutionNotAllowedException.staleState())
                .given(hashAcceptService).triggerAccept(eq(1L), eq("b"), any(), any());

        mvc.perform(post(ACCEPT).param("typedName", "a").accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
        mvc.perform(post(ACCEPT).param("typedName", "b").accept(MediaType.APPLICATION_JSON)).andExpect(status().isConflict());
        mvc.perform(post(ACCEPT).accept(MediaType.APPLICATION_JSON)).andExpect(status().isBadRequest());
    }

    // ==== 확인 창 조각 ====================================================

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("확인 창 200: 입력할 자원명과, 수용하면 승인이 취소된다는 안내와 그 영향 문장이 모두 선다")
    void confirm_showsNotice() throws Exception {
        given(hashAcceptService.confirmOf(eq(1L), any()))
                .willReturn(new AcceptConfirmResponse("MS04-CE0 F29", "수용하면 이 BIOS 펌웨어의 승인이 취소됩니다.",
                        List.of("이 펌웨어를 지정한 할당으로 프로비저닝 중인 서버가 있습니다.")));

        mvc.perform(get(CONFIRM))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("MS04-CE0 F29")))
                .andExpect(content().string(containsString("수용하면 이 BIOS 펌웨어의 승인이 취소됩니다.")))
                .andExpect(content().string(containsString("<li>이 펌웨어를 지정한 할당으로 프로비저닝 중인 서버가 있습니다.</li>")))
                .andExpect(content().string(containsString("data-modal-confirm")));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("확인 창 200: 함께 바뀌는 것이 없는 자원은 안내 줄이 없다")
    void confirm_withoutNotice() throws Exception {
        given(hashAcceptService.confirmOf(eq(1L), any())).willReturn(new AcceptConfirmResponse("Rocky Linux 9.6 dvd.iso", null, List.of()));

        mvc.perform(get(CONFIRM))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Rocky Linux 9.6 dvd.iso")))
                .andExpect(content().string(not(containsString("승인이 취소됩니다"))))
                .andExpect(content().string(not(containsString("n-alert-list"))));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("확인 창 403, 404, 409: 등급이 모자라거나 드리프트가 없거나 상태가 바뀌었다")
    void confirm_rejections() throws Exception {
        willThrow(new DriftAccessDeniedException(DriftAction.ACCEPT_CONTENT)).given(hashAcceptService).confirmOf(eq(1L), any());
        willThrow(new DriftNotFoundException(2L)).given(hashAcceptService).confirmOf(eq(2L), any());
        willThrow(DriftResolutionNotAllowedException.staleState()).given(hashAcceptService).confirmOf(eq(3L), any());

        mvc.perform(get(CONFIRM).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString(DENIED)));
        mvc.perform(get("/maintenance/reconciliation/drifts/2/accept-hash/confirm").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
        mvc.perform(get("/maintenance/reconciliation/drifts/3/accept-hash/confirm").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict());
    }

    // ==== 화면의 1차 차단 ====================================================

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("목록: 등급이 모자라면 내용 변경의 [해결] 이 비활성이고 사유가 버튼 곁에 실린다")
    void list_disablesAcceptWithReason() throws Exception {
        givenList();
        given(hashAcceptService.permissionBlock(Set.of(Role.ADMIN, Role.USER))).willReturn(Optional.of(DENIED));

        mvc.perform(get("/maintenance/reconciliation"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"" + DENIED + "\"")))
                .andExpect(content().string(containsString("data-accept-confirm-url=\"/maintenance/reconciliation/drifts/1/accept-hash/confirm\"")))
                .andExpect(content().string(containsString("disabled=\"disabled\">해결</button>")));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("목록: 최고 관리자에게는 [해결] 이 열려 있고 등급 사유가 없다")
    void list_enablesAcceptForSuperAdmin() throws Exception {
        givenList();
        given(hashAcceptService.permissionBlock(any())).willReturn(Optional.empty());

        mvc.perform(get("/maintenance/reconciliation"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(DENIED))))
                .andExpect(content().string(not(containsString("disabled=\"disabled\">해결</button>"))));
    }
}
