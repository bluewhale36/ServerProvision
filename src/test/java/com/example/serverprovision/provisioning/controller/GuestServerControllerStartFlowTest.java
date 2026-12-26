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
import com.example.serverprovision.provisioning.assignment.service.ProvisioningStartBlocks;
import com.example.serverprovision.provisioning.assignment.service.StartBlockVerdict;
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

    @MockitoBean com.example.serverprovision.execution.service.GuestPowerControlService guestPowerControlService;
    @MockitoBean GuestServerCommandService commandService;
    // U3-1 — 개시는 provisioning 측 오케스트레이터(AssignmentStartService)가 소유한다(D-D). 컨트롤러는 이걸 호출.
    @MockitoBean AssignmentCommandService assignmentCommandService;
    @MockitoBean AssignmentQueryService assignmentQueryService;
    @MockitoBean AssignmentStartService assignmentStartService;
    @MockitoBean ProvisioningStartBlocks provisioningStartBlocks;   // S23-2-3
    @MockitoBean com.example.serverprovision.execution.collection.service.BiosCollectionQueryService biosCollectionQueryService;
    /** BIOS 자료 수집의 판 기본값: 버튼 없음, 수집 기록 없음. 수집 화면을 검사하는 테스트가 따로 덮는다. */
    @org.junit.jupiter.api.BeforeEach
    void noBiosCollectionByDefault() {
        org.mockito.BDDMockito.given(biosCollectionQueryService.panelOf(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .willReturn(new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse(
                        false, java.util.List.of(), java.util.List.of(), false, null));
    }

    /** S23-2-3 — 개시 사유 판정 기본값: 막는 사유 없음. 개시 화면을 검사하는 테스트가 따로 덮는다. */
    @org.junit.jupiter.api.BeforeEach
    void openStartBlocksByDefault() {
        org.mockito.BDDMockito.given(provisioningStartBlocks.of(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .willReturn(new StartBlockVerdict(java.util.List.of(), false));
    }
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
    private static final String BIOS_SETTING_BLOCKED =
            "BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 펌웨어 파일을 찾을 수 없습니다.";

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

        verify(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());
    }

    // ==== 404 / 409 (안전망 — 신규 예외 실트리거) ======================

    @Test
    @DisplayName("POST /{id}/start — 없는 id → 404 (advice)")
    void start_notFound_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(new GuestServerNotFoundException(id)).given(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /{id}/start — 이미 개시된 서버(direct POST) → 409 (ProvisioningStartRejected)")
    void start_alreadyStarted_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningStartRejectedException.alreadyStarted(id))
                .given(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.TEXT_HTML))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST /{id}/start — 회수된 서버(direct POST) → 409 (ProvisioningStartRejected)")
    void start_decommissioned_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningStartRejectedException.decommissioned(id))
                .given(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());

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
                .given(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.TEXT_HTML))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("상세 렌더 — 미개시 + 미할당: 개시 폼 비노출 · 버튼 잠금 안내 (U3-6 UI 1차 차단)")
    void detail_startableUnassigned_locksButton() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(
                detail(id, GuestServerStatus.REGISTERED, null, null, true));   // 기본 스텁 = 미할당 계획
        given(provisioningStartBlocks.of(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any()))
                .willReturn(new StartBlockVerdict(List.of("세팅 정의서가 할당되지 않았습니다. 정의서를 할당한 뒤 개시할 수 있습니다."), false));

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
                p.startable(), p.markFailable(), p.retryable(), p.retryBlocked(), p.disruptionBlocked());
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
                .given(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString(BMC_OUTSIDE + " " + LAN_OUTSIDE)));
    }

    @Test
    @DisplayName("상세 렌더 — 할당됨 + 네트워크 사유 2 개: 개시 폼 비노출 · 사유는 비활성 버튼 감싸개에 이어서(11-22 사용자 결정) · 안내 줄 없음")
    void detail_networkBlocked_showsAllReasons() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentQueryService.plannedPhasesOf(id)).willReturn(assignedPlan());
        given(queryService.findDetail(id)).willReturn(detailWithNetworkReasons(id, List.of(BMC_OUTSIDE, LAN_OUTSIDE)));
        given(provisioningStartBlocks.of(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any()))
                .willReturn(new StartBlockVerdict(List.of(BMC_OUTSIDE, LAN_OUTSIDE), false));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(startActionUrl(id)))))
                .andExpect(content().string(containsString("data-tooltip=\"" + BMC_OUTSIDE + " " + LAN_OUTSIDE + "\"")))
                .andExpect(content().string(not(containsString(">" + BMC_OUTSIDE + "</p>"))))
                .andExpect(content().string(not(containsString("[프로비저닝 개시]</strong> 를 눌러야 진행됩니다"))));
    }

    @Test
    @DisplayName("상세 렌더 — 미할당 + 네트워크 사유: 감싸개 사유에서 미할당 문구가 맨 앞, 두 이유가 함께")
    void detail_unassignedAndNetworkBlocked_showsBoth() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithNetworkReasons(id, List.of(BMC_OUTSIDE)));   // 기본 스텁 = 미할당
        // S23-2-3 — 사유 목록은 ProvisioningStartBlocks 가 미할당, 보드, 네트워크 순으로 만든다(화면은 받은 순서대로 그린다).
        given(provisioningStartBlocks.of(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any()))
                .willReturn(new StartBlockVerdict(List.of("세팅 정의서가 할당되지 않았습니다. 정의서를 할당한 뒤 개시할 수 있습니다.", BMC_OUTSIDE), false));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"세팅 정의서가 할당되지 않았습니다. 정의서를 할당한 뒤 개시할 수 있습니다. " + BMC_OUTSIDE + "\"")));
    }

    @Test
    @DisplayName("S23-2-3 상세 렌더 — 보드 사유(미검증)가 비활성 개시 버튼의 감싸개에 선다")
    void detail_boardUnverified_blocksStart() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithNetworkReasons(id, List.of()));
        String reason = "이 서버의 메인보드(MS99-XX0)는 아직 지원으로 승인되지 않았습니다.";
        given(provisioningStartBlocks.of(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any()))
                .willReturn(new StartBlockVerdict(List.of(reason), false));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"n-btn-tooltip-wrap\" data-tooltip=\"" + reason + "\"")))
                .andExpect(content().string(containsString("type=\"button\" class=\"n-btn n-btn-secondary\" disabled>프로비저닝 개시</button>")));
    }

    @Test
    @DisplayName("상세 렌더: BIOS 설정 사유(구울 BIOS 펌웨어를 쓸 수 없음)가 비활성 개시 버튼의 감싸개에 선다")
    void detail_biosSettingBlocked_blocksStart() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithNetworkReasons(id, List.of()));
        given(provisioningStartBlocks.of(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any()))
                .willReturn(new StartBlockVerdict(List.of(BIOS_SETTING_BLOCKED), false));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"n-btn-tooltip-wrap\" data-tooltip=\"" + BIOS_SETTING_BLOCKED + "\"")))
                .andExpect(content().string(containsString("type=\"button\" class=\"n-btn n-btn-secondary\" disabled>프로비저닝 개시</button>")))
                .andExpect(content().string(not(containsString(startActionUrl(id)))));
    }

    @Test
    @DisplayName("POST /{id}/start: BIOS 설정 사유로 막힌 서버를 직접 개시하면 409 이고 본문이 화면의 사유와 같은 문장이다")
    void start_biosSettingBlocked_returns409WithSameSentence() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningStartRejectedException.biosSettingBlocked(BIOS_SETTING_BLOCKED))
                .given(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value(BIOS_SETTING_BLOCKED));
    }

    @Test
    @DisplayName("POST /{id}/start: 굽기 목표의 내용 변경으로 막힌 서버를 직접 개시하면 409 이고 본문이 화면의 사유와 같은 문장이다(HF67)")
    void start_firmwareContentChanged_returns409WithSameSentence() throws Exception {
        UUID id = UUID.randomUUID();
        String reason = "BIOS 펌웨어 파일의 내용이 등록한 때와 달라 자원 무결성 점검에서 내용 변경을 해결해야 합니다.";
        willThrow(ProvisioningStartRejectedException.firmwareBlocked(List.of(reason)))
                .given(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value(reason));
    }

    @Test
    @DisplayName("POST /{id}/start: 설치 ISO 를 쓸 수 없어 막힌 서버를 직접 개시하면 409 이고 본문이 화면의 사유와 같은 문장이다(HF72)")
    void start_installIsoUnusable_returns409WithSameSentence() throws Exception {
        UUID id = UUID.randomUUID();
        String reason = "정의서의 설치 ISO(rocky.iso)가 비활성 상태입니다. ISO 를 활성화해야 합니다.";
        willThrow(ProvisioningStartRejectedException.installIsoBlocked(reason))
                .given(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value(reason));
    }

    @Test
    @DisplayName("S23-2-3 상세 렌더 — 최고 관리자 검증 개시: 버튼은 열리고 경고 한 줄 + 확인 창 표지")
    void detail_verificationStart_warnsAndConfirms() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithNetworkReasons(id, List.of()));
        given(provisioningStartBlocks.of(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any()))
                .willReturn(new StartBlockVerdict(List.of(), true));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-confirm-verification-start=\"true\"")))
                .andExpect(content().string(containsString("최고 관리자는 검증 개시로 진행할 수 있습니다.")))
                .andExpect(content().string(containsString("id=\"serverVerificationStartModal\"")));
    }

    @Test
    @DisplayName("S23-2-3 상세 렌더 — 최고 관리자: 미할당이 남아도 미검증 경고 줄이 선다(CP5 O-1) · 버튼은 비활성")
    void detail_verificationWarningWithOtherReasons() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithNetworkReasons(id, List.of()));
        given(provisioningStartBlocks.of(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any()))
                .willReturn(new StartBlockVerdict(List.of("세팅 정의서가 할당되지 않았습니다. 정의서를 할당한 뒤 개시할 수 있습니다."), true));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"n-next-hint n-hint-warn\"")))
                .andExpect(content().string(containsString("type=\"button\" class=\"n-btn n-btn-secondary\" disabled>프로비저닝 개시</button>")))
                .andExpect(content().string(not(containsString("data-confirm-verification-start"))));
    }

    @Test
    @DisplayName("S23-2-3 POST /{id}/start — 보드 사유(미검증 · 제조사)면 409")
    void start_boardBlocked_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningStartRejectedException.boardBlocked("이 제조사는 자동 프로비저닝을 지원하지 않습니다."))
                .given(assignmentStartService).startProvisioning(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any());

        mvc.perform(post("/provisioning/server/{id}/start", id).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("이 제조사는 자동 프로비저닝을 지원하지 않습니다.")));
    }
    // ==== BIOS 자료 수집의 판 ======================

    private static final String COLLECT_OPENER = "data-collection-opener";

    private com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse panel(
            boolean offered, java.util.List<String> blocks, boolean retryAllowed,
            com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse.CurrentResponse current) {
        return new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse(
                offered, blocks,
                java.util.List.of(new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse
                        .CandidateResponse(47L, "MS73-HB1 BIOS", "F47", null)),
                retryAllowed, current);
    }

    private com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse.CurrentResponse current(
            String stage, boolean running, boolean failed, boolean locked, boolean retryable, String failureMessage) {
        return new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse.CurrentResponse(
                7L, "MS73-HB1 BIOS", "F47", "kim.admin", stage, running, !running && !failed, failed, false, locked, retryable,
                failureMessage, null,
                new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse.FirmwareLink(5L, 47L),
                T, running ? null : T.plusMinutes(5));
    }

    private void panelIs(UUID id, com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse panel) {
        given(queryService.findDetail(id)).willReturn(detail(id, GuestServerStatus.REGISTERED, null, null, true));
        given(biosCollectionQueryService.panelOf(org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.any()))
                .willReturn(panel);
    }

    @Test
    @DisplayName("상세 렌더: 고르기 창의 고를 수 없는 펌웨어는 입력이 막혀 있고 사유가 진한 글자의 줄로 보인다")
    void detail_collectionPickerBlockedRow() throws Exception {
        UUID id = UUID.randomUUID();
        var blocked = new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse
                .CandidateResponse(44L, "MS73-HB1 BIOS", "F44", "승인된 펌웨어로는 서버 개요에서 BIOS 자료를 수집할 수 없습니다.");
        var open = new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse
                .CandidateResponse(47L, "MS73-HB1 BIOS", "F47", null);
        panelIs(id, new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse(
                true, java.util.List.of(), java.util.List.of(open, blocked), true, null));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "<span class=\"n-option-reason\">승인된 펌웨어로는 서버 개요에서 BIOS 자료를 수집할 수 없습니다.</span>")));
    }

    @Test
    @DisplayName("상세 렌더: 수집을 시작할 수 있으면 여는 버튼과 고르기 창이 있고, 창의 폼이 시작 주소로 보낸다")
    void detail_collectionStartable() throws Exception {
        UUID id = UUID.randomUUID();
        panelIs(id, panel(true, java.util.List.of(), true, null));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(COLLECT_OPENER)))
                .andExpect(content().string(containsString("id=\"biosCollectionPicker\"")))
                .andExpect(content().string(containsString("data-collection-submit disabled>수집 시작</button>")))
                .andExpect(content().string(containsString("data-collection-prompt>수집할 펌웨어를 골라야 합니다.</p>")))
                .andExpect(content().string(containsString("/provisioning/server/" + id + "/bios-collection\"")))
                .andExpect(content().string(containsString("MS73-HB1 BIOS F47")))
                .andExpect(content().string(containsString("개시 전")));
    }

    @Test
    @DisplayName("상세 렌더: 시작이 막혔으면 버튼이 비활성이고 사유가 버튼 곁에 실린다")
    void detail_collectionBlocked() throws Exception {
        UUID id = UUID.randomUUID();
        panelIs(id, panel(true, java.util.List.of("진단 수집이 끝나지 않았습니다."), true, null));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(COLLECT_OPENER))))
                .andExpect(content().string(containsString("data-tooltip=\"진단 수집이 끝나지 않았습니다.\"")))
                .andExpect(content().string(containsString("disabled>BIOS 자료 수집</button>")));
    }

    @Test
    @DisplayName("상세 렌더: 버튼을 두지 않는 사용자에게는 여는 버튼도 고르기 창도 없다")
    void detail_collectionNotOffered() throws Exception {
        UUID id = UUID.randomUUID();
        panelIs(id, new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse(
                false, java.util.List.of(), java.util.List.of(), false, null));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(COLLECT_OPENER))))
                .andExpect(content().string(not(containsString("biosCollectionPicker"))))
                .andExpect(content().string(not(containsString(">BIOS 자료 수집</th>"))));
    }

    @Test
    @DisplayName("상세 렌더: 수집이 진행 중이면 단계와 잠금 안내가 보이고 회수 버튼이 같은 사유로 막힌다. 서버 상태는 개시 전이다")
    void detail_collectionRunning() throws Exception {
        UUID id = UUID.randomUUID();
        panelIs(id, panel(true, java.util.List.of("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."), true,
                current("굽는 중", true, false, false, false, null)));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">BIOS 자료 수집</th>")))
                .andExpect(content().string(containsString("굽는 중")))
                .andExpect(content().string(containsString("BIOS 자료 수집 중")))
                .andExpect(content().string(containsString("끝날 때까지 할당, 개시, 전원, 회수가 잠깁니다.")))
                .andExpect(content().string(containsString("data-tooltip=\"BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.\"")))
                .andExpect(content().string(containsString("개시 전")));
    }

    @Test
    @DisplayName("상세 렌더: 굽는 도중 실패한 수집은 경보 띠에 실패 문장과 회수 안내를 보인다")
    void detail_collectionLockedFailure() throws Exception {
        UUID id = UUID.randomUUID();
        panelIs(id, panel(true, java.util.List.of("BIOS 자료 수집이 실패한 서버입니다. 서버를 회수한 뒤 다시 등록해야 합니다."), true,
                current("굽는 중", false, true, true, false, "BIOS 굽기가 실패했습니다.")));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<strong>BIOS 자료 수집 실패</strong>")))
                .andExpect(content().string(containsString("BIOS 굽기가 실패했습니다.")))
                .andExpect(content().string(containsString("서버를 회수한 뒤 다시 등록해야 합니다.")));
    }

    @Test
    @DisplayName("상세 렌더: 재시도할 수 있는 실패는 재시도 버튼을 두고 경보 띠에는 싣지 않는다")
    void detail_collectionRetryable() throws Exception {
        UUID id = UUID.randomUUID();
        panelIs(id, panel(true, java.util.List.of(), true,
                current("복귀 대기", false, true, false, true, "전원을 넣은 뒤 서버가 돌아오지 않았습니다.")));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/bios-collection/7/retry")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-outline-info\">BIOS 자료 수집 재시도</button>")))
                .andExpect(content().string(containsString("전원을 넣은 뒤 서버가 돌아오지 않았습니다.")))
                .andExpect(content().string(not(containsString("<strong>BIOS 자료 수집 실패</strong>"))));
    }

    @Test
    @DisplayName("상세 렌더: 수집 때문에 할당이 막힌 서버의 계획 판에는 재등록 안내를 붙이지 않는다. 그 안내는 회수된 서버의 것이다")
    void detail_collectionBlockedAssignmentHasNoReregisterHint() throws Exception {
        UUID id = UUID.randomUUID();
        String reason = "BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
        panelIs(id, panel(true, java.util.List.of(reason), true, current("굽는 중", true, false, false, false, null)));
        given(assignmentQueryService.assignmentForm(any(UUID.class), anyList()))
                .willReturn(new AssignmentFormResponse(reason, java.util.List.of()));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<b>" + reason + "</b>")))
                .andExpect(content().string(not(containsString("물리 서버를 PXE 로 재등록해야 합니다."))));
    }


    @Test
    @DisplayName("상세 렌더: '확인 필요' 로 닫힌 수집은 주의 배지와 문장, 다음 할 일이 보이고 재시도가 열려 있다. 펌웨어 이름은 그 펌웨어 칸으로 간다(S25-5-3)")
    void detail_collectionNeedsReview() throws Exception {
        UUID id = UUID.randomUUID();
        var current = new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse.CurrentResponse(
                7L, "MS73-HB1 BIOS", "F47", "kim.admin", "버전 확인 완료", false, false, false, true, false, true,
                "BMC 에서 받은 BIOS 자료를 저장하지 않았습니다. 속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 2개가 있습니다.",
                "자료를 바꾸려면 최고 관리자가 승인을 취소한 뒤 다시 수집해야 합니다.",
                new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse.FirmwareLink(5L, 47L),
                T, T.plusMinutes(5));
        panelIs(id, panel(false, java.util.List.of(), true, current));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-orange\">확인 필요</span>")))
                .andExpect(content().string(containsString("BMC 에서 받은 BIOS 자료를 저장하지 않았습니다. 속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 2개가 있습니다.")))
                .andExpect(content().string(containsString("자료를 바꾸려면 최고 관리자가 승인을 취소한 뒤 다시 수집해야 합니다.")))
                .andExpect(content().string(containsString("href=\"/management/bios?selectBoardId=5&amp;selectId=47\"")))
                .andExpect(content().string(containsString("/bios-collection/7/retry\"")))
                .andExpect(content().string(not(containsString("BIOS 자료 수집 실패"))))
                .andExpect(content().string(not(containsString("<span class=\"n-badge n-badge-red\">실패</span>"))));
    }

    // ==== 재시도 막힘 렌더 (R21-2 OQ1) ====

    @Test
    @DisplayName("상세 렌더 — 펌웨어 실패로 재시도가 막히면 경보 띠만 사유를 말하고, 막힌 [재시도] 버튼과 곁 글자는 없다")
    void detail_retryBlocked_onlyAlertBandSaysWhy() throws Exception {
        UUID id = UUID.randomUUID();
        GuestServerDetailResponse.Progress failed = new GuestServerDetailResponse.Progress(
                ProvisioningPhase.FIRMWARE_UPDATING, T, T, T, ProvisioningPhaseStep.BIOS_UPDATING, null,
                false, false, false, true, false);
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
