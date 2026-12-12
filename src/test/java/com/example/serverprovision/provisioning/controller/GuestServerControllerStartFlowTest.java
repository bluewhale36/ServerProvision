package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.support.FixedClockTestConfig;
import org.springframework.context.annotation.Import;
import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.exception.ProvisioningStartRejectedException;
import com.example.serverprovision.execution.service.GuestServerCommandService;
import com.example.serverprovision.execution.service.GuestServerQueryService;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentFormResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentPlanResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.DefinitionOptionResponse;
import com.example.serverprovision.provisioning.assignment.enums.AssignmentState;
import com.example.serverprovision.provisioning.assignment.service.AssignmentCommandService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentQueryService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentStartService;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
import com.example.serverprovision.provisioning.group.service.GuestServerGroupQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E1-0a CP4 — 프로비저닝 개시 플로우 통합 테스트 (DEC-26). Mocking 은 Service 단까지 —
 * plain form PRG 컨트롤러 + {@code WebExceptionHandler} 의 404/409 매핑이 실제로 실행된다.
 * 상세 렌더 3분기(미개시 버튼 노출 / 개시됨 비노출 / 회수 비노출)는 startable 플래그가
 * 서버 가드와 같은 SSOT 에서 왔음을 바디로 검증한다.
 */
@Import(FixedClockTestConfig.class)
@WebMvcTest(controllers = GuestServerController.class)
class GuestServerControllerStartFlowTest {

    @Autowired MockMvc mvc;

    @MockitoBean GuestServerQueryService queryService;

    @MockitoBean com.example.serverprovision.global.redfish.RedfishPowerService redfishPowerService;   // HF15-1 — [재시도 후 네트워크 부팅]
    @MockitoBean GuestServerCommandService commandService;
    // U3-1 — 개시는 provisioning 측 오케스트레이터(AssignmentStartService)가 소유한다(D-D). 컨트롤러는 이걸 호출.
    @MockitoBean AssignmentCommandService assignmentCommandService;
    @MockitoBean AssignmentQueryService assignmentQueryService;
    @MockitoBean AssignmentStartService assignmentStartService;
    @MockitoBean SettingQueryService settingQueryService;
    // U3-4 — 목록이 소속 그룹 배지를 합성하므로 컨트롤러가 이 빈을 요구한다.
    @MockitoBean GuestServerGroupQueryService groupQueryService;
    @MockitoBean com.example.serverprovision.execution.service.GuestServerLookupService lookupService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @BeforeEach
    void stubAssignmentPlan() {
        given(assignmentQueryService.plannedPhasesOf(org.mockito.ArgumentMatchers.any(UUID.class)))
                .willReturn(AssignmentPlanResponse.unassigned());
        // U3-5-a — 할당 폼 재료. 판정은 별도 테스트가 다루므로 여기서는 차단 없이 그대로 통과시킨다
        // (기존 시나리오의 관심사는 선택지 렌더 · 개시 버튼 노출이지 할당 가능성이 아니다).
        given(assignmentQueryService.assignmentForm(any(UUID.class), anyList()))
                .willAnswer(invocation -> new AssignmentFormResponse(null,
                        invocation.<java.util.List<SettingSummaryResponse>>getArgument(1).stream()
                                .map(summary -> new DefinitionOptionResponse(summary, null, null))
                                .toList()));
    }

    private static final LocalDateTime T = LocalDateTime.of(2026, 7, 12, 12, 0);

    /** 신호 상태만 다른 상세 fixture — progress 3분기(미개시 / 개시됨 / 회수됨)를 만든다. */
    private GuestServerDetailResponse detail(
            UUID id, GuestServerStatus status, LocalDateTime decommissionedAt,
            LocalDateTime startedAt, boolean startable) {
        return new GuestServerDetailResponse(
                id, "web-01", null, null, UUID.randomUUID(), "464331aabbcc", null, null,
                status, decommissionedAt, T, T,
                null, null, List.of(),
                new GuestServerDetailResponse.Progress(
                        ProvisioningPhase.DIAGNOSE_LINUX, T, startedAt, null, null, null, startable,
                        false, false, false, false),
                null,   // E2-1-b firmwarePlan — 이 흐름과 무관
                null,   // E2-2 firmwareFlash — 집행 미착수 fixture
                null,   // E2-4 firmwareSetting — 집행 미착수 fixture
                null,   // E4-1-a-3 windowsInstall — 창 밖 fixture
                null,   // E3.5-2 raidPlan — 계획 창 밖 fixture
                List.of(),   // E3.5-4 raidVolumes — 검증 통과 전 fixture
                List.of());
    }

    private String startActionUrl(UUID id) {
        return "/provisioning/server/" + id + "/start";
    }

    /** U3-6 — 활성 할당이 있는 계획(개시 버튼이 열리는 조건의 다른 반쪽). */
    private static AssignmentPlanResponse assignedPlan() {
        return new AssignmentPlanResponse(true, "web-standard", AssignmentState.ACTIVE_UNCONSUMED,
                null, null, List.of(ProvisioningPhase.DIAGNOSE_LINUX));
    }

    // ==== 성공 ========================================================

    @Test
    @DisplayName("POST /{id}/start — 개시 성공 302 redirect + service 호출")
    void start_success_redirects() throws Exception {
        UUID id = UUID.randomUUID();

        mvc.perform(post("/provisioning/server/{id}/start", id))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/provisioning/server/" + id));

        verify(assignmentStartService).startProvisioning(id);
    }

    // ==== 404 / 409 (안전망 — 신규 예외 실트리거) ======================

    @Test
    @DisplayName("POST /{id}/start — 없는 id → 404 (advice)")
    void start_notFound_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(new GuestServerNotFoundException(id)).given(assignmentStartService).startProvisioning(id);

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /{id}/start — 이미 개시된 서버(direct POST) → 409 (ProvisioningStartRejected)")
    void start_alreadyStarted_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningStartRejectedException.alreadyStarted(id))
                .given(assignmentStartService).startProvisioning(id);

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.TEXT_HTML))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST /{id}/start — 회수된 서버(direct POST) → 409 (ProvisioningStartRejected)")
    void start_decommissioned_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningStartRejectedException.decommissioned(id))
                .given(assignmentStartService).startProvisioning(id);

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.TEXT_HTML))
                .andExpect(status().isConflict());
    }

    // ==== 상세 렌더 3분기 — UI 1차 차단(startable SSOT) ================

    @Test
    @DisplayName("상세 렌더 — 미개시 + 할당된 서버: 개시 버튼 폼 노출 + '개시 전' 표시 (U3-6 — 할당이 조건의 반쪽)")
    void detail_notStarted_showsStartButton() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentQueryService.plannedPhasesOf(id)).willReturn(assignedPlan());
        given(queryService.findDetail(id)).willReturn(
                detail(id, GuestServerStatus.REGISTERED, null, null, true));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(startActionUrl(id))))
                .andExpect(content().string(containsString("개시 전")));
    }

    @Test
    @DisplayName("상세 렌더 — 개시된 서버: 버튼 비노출 + 개시 시각 표시")
    void detail_started_hidesStartButton() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(
                detail(id, GuestServerStatus.PROVISIONING, null, T, false));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(startActionUrl(id)))))
                .andExpect(content().string(containsString("2026-07-12 12:00:00")));
    }

    @Test
    @DisplayName("상세 렌더 — 회수된 서버: 버튼 비노출 (UI 1차 차단 — 409 는 direct POST 전용)")
    void detail_decommissioned_hidesStartButton() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(
                detail(id, GuestServerStatus.DECOMMISSIONED, T, null, false));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(startActionUrl(id)))));
    }

    // ==== U3-6 — 미할당 개시 차단(즉시 종단 함정) ======================

    @Test
    @DisplayName("POST /{id}/start — 정의서 미할당(direct POST) → 409 (U3-6 안전망)")
    void start_unassigned_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningStartRejectedException.unassigned(id))
                .given(assignmentStartService).startProvisioning(id);

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.TEXT_HTML))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("상세 렌더 — 미개시 + 미할당: 개시 폼 비노출 · 버튼 잠금 안내 (U3-6 UI 1차 차단)")
    void detail_startableUnassigned_locksButton() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(
                detail(id, GuestServerStatus.REGISTERED, null, null, true));   // 기본 스텁 = 미할당 계획

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(startActionUrl(id)))))
                .andExpect(content().string(containsString("할당한 뒤 개시할 수 있습니다")));
    }

    // ==== U7 — 프로비저닝 허용 대역 판정 ============================

    private static final String BMC_OUTSIDE = "BMC 주소가 프로비저닝 허용 대역 밖에 있습니다(BMC 192.168.10.21, 허용 대역 10.1.1.0/24). "
            + "BMC 가 프로비저닝 네트워크에 연결돼 있는지 확인해야 합니다.";
    private static final String LAN_OUTSIDE = "LAN 주소가 프로비저닝 허용 대역 밖에 있습니다(LAN 172.16.3.40, 허용 대역 10.1.1.0/24). "
            + "서버의 LAN 이 프로비저닝 네트워크에 연결돼 있는지 확인해야 합니다.";

    private GuestServerDetailResponse detailWithNetworkReasons(UUID id, List<String> reasons) {
        GuestServerDetailResponse base = detail(id, GuestServerStatus.REGISTERED, null, null, true);
        GuestServerDetailResponse.Progress p = base.progress();
        GuestServerDetailResponse.Progress blocked = new GuestServerDetailResponse.Progress(
                p.currentPhase(), p.lastTransitionAt(), p.startedAt(), p.failedAt(), p.failedStepCode(), p.completedAt(),
                p.startable(), p.markFailable(), p.retryable(), p.retryBlocked(), p.disruptionBlocked(), reasons);
        return new GuestServerDetailResponse(
                id, "web-01", null, null, UUID.randomUUID(), "464331aabbcc", null, null,
                GuestServerStatus.REGISTERED, null, T, T, null, null, List.of(), blocked,
                null, null, null, null, null, List.of(), List.of());
    }

    @Test
    @DisplayName("POST /{id}/start — 허용 대역 밖(direct POST) → 409 + 사유 문구 (U7 안전망)")
    void start_outsideAllowedRange_returns409WithReasons() throws Exception {
        UUID id = UUID.randomUUID();
        com.example.serverprovision.global.systemsetting.vo.ProvisioningAllowedCidr range =
                com.example.serverprovision.global.systemsetting.vo.ProvisioningAllowedCidr.parse("10.1.1.0/24");
        willThrow(ProvisioningStartRejectedException.outsideAllowedRange(id, List.of(
                new com.example.serverprovision.execution.vo.StartNetworkBlock(
                        com.example.serverprovision.execution.enums.StartNetworkBlockKind.BMC_OUTSIDE,
                        com.example.serverprovision.execution.vo.IpAddressVO.of("192.168.10.21"), range),
                new com.example.serverprovision.execution.vo.StartNetworkBlock(
                        com.example.serverprovision.execution.enums.StartNetworkBlockKind.LAN_OUTSIDE,
                        com.example.serverprovision.execution.vo.IpAddressVO.of("172.16.3.40"), range))))
                .given(assignmentStartService).startProvisioning(id);

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString(BMC_OUTSIDE + " " + LAN_OUTSIDE)));
    }

    @Test
    @DisplayName("상세 렌더 — 할당됨 + 네트워크 사유 2 개: 개시 폼 비노출 · 이유마다 안내 한 줄 · 버튼에 사유를 다시 달지 않음")
    void detail_networkBlocked_showsAllReasons() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentQueryService.plannedPhasesOf(id)).willReturn(assignedPlan());
        given(queryService.findDetail(id)).willReturn(detailWithNetworkReasons(id, List.of(BMC_OUTSIDE, LAN_OUTSIDE)));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(startActionUrl(id)))))
                .andExpect(content().string(not(containsString("data-tooltip=\"" + BMC_OUTSIDE))))
                .andExpect(content().string(containsString(">" + BMC_OUTSIDE + "</p>")))
                .andExpect(content().string(containsString(">" + LAN_OUTSIDE + "</p>")))
                .andExpect(content().string(not(containsString("[프로비저닝 개시]</strong> 를 눌러야 진행됩니다"))));
    }

    @Test
    @DisplayName("상세 렌더 — 미할당 + 네트워크 사유: 미할당 문구가 맨 앞, 두 이유가 함께")
    void detail_unassignedAndNetworkBlocked_showsBoth() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithNetworkReasons(id, List.of(BMC_OUTSIDE)));   // 기본 스텁 = 미할당

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesPattern("(?s).*>세팅 정의서가 할당되지 않았습니다\\. 정의서를 할당한 뒤 개시할 수 있습니다\\.</p>.*>"
                        + java.util.regex.Pattern.quote(BMC_OUTSIDE) + "</p>.*")));
    }

    // ==== 재시도 막힘 렌더 (R21-2 OQ1) ====

    @Test
    @DisplayName("상세 렌더 — 펌웨어 실패로 재시도가 막히면 경보 띠만 사유를 말하고, 막힌 [재시도] 버튼과 곁 글자는 없다")
    void detail_retryBlocked_onlyAlertBandSaysWhy() throws Exception {
        UUID id = UUID.randomUUID();
        GuestServerDetailResponse.Progress failed = new GuestServerDetailResponse.Progress(
                ProvisioningPhase.FIRMWARE_UPDATING, T, T, T, ProvisioningPhaseStep.BIOS_UPDATING, null,
                false, false, false, true, false, List.of());
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "web-01", null, null, UUID.randomUUID(), "464331aabbcc", null, null,
                GuestServerStatus.FAILED, null, T, T, null, null, List.of(), failed,
                null, null, null, null, null, List.of(), List.of()));

        String html = mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String reason = "펌웨어를 쓰는 도중 실패한 서버는 원인을 확인하기 전에 다시 시도할 수 없습니다.";
        org.assertj.core.api.Assertions.assertThat(html.split(java.util.regex.Pattern.quote(reason), -1)).hasSize(2);
        org.assertj.core.api.Assertions.assertThat(html).doesNotContain("재시도(차단)").doesNotContain("원인 확인 전 재시도할 수 없습니다");
        org.assertj.core.api.Assertions.assertThat(html).doesNotContain("/provisioning/server/" + id + "/retry\"");
    }
}
