package com.example.serverprovision.execution.controller;

import com.example.serverprovision.execution.dto.response.OsInstallCompletionResponse;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallCompletionService;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.exception.AgentReportRejectedException;
import com.example.serverprovision.global.exception.UserFacingMessage;
import com.example.serverprovision.global.security.springsecurity.guest.GuestPrincipal;
import com.example.serverprovision.global.security.springsecurity.guest.GuestTestSupport;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E4-1-c-5 — Ubuntu 완료 보고 · 설치 오류 보고 창구의 HTTP 계층. 서비스까지만 mock 이고 @Valid 제약과 JSON advice 의 400 · 409
 * 매핑은 실제로 돈다. 404 범주는 없다(RHEL · Windows 창구와 같음).
 */
@WebMvcTest(controllers = UbuntuInstallReportRestController.class)
class UbuntuInstallReportRestControllerTest {

    private static final String TOKEN = "a3f9d2c8b41e4f7a9c0d5e6f7a8b9c1d";
    private static final GuestPrincipal GUEST = new GuestPrincipal(UUID.randomUUID(), UUID.randomUUID());
    private static final String URL = "/api/pxe/v1/agent/ubuntu/complete";
    private static final String FAILED_URL = "/api/pxe/v1/agent/ubuntu/install-failed";
    private static final String BODY = """
            {"osId":"ubuntu","osVersion":"24.04","osPrettyName":"Ubuntu 24.04.1 LTS",
             "kernel":"6.8.0-41-generic","hostname":"ubuntu-node-01",
             "rootDisk":"wwn-0x600508e000000000","systemUuid":"4c4c4544-0042-3510-8051-b4c04f4e3332"}
            """;

    @Autowired MockMvc mvc;
    @MockitoBean UbuntuInstallCompletionService completionService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @BeforeEach
    void authenticateAsGuest() {
        GuestTestSupport.authenticateAs(GUEST.guestServerId(), GUEST.systemUUID());
    }

    @AfterEach
    void clearGuest() {
        GuestTestSupport.clear();
    }

    @Test
    @DisplayName("완료 200 — 닫힘 · 종단, 요청 필드가 서비스에 그대로 간다")
    void complete_closed() throws Exception {
        given(completionService.complete(eq(GUEST), any())).willReturn(new OsInstallCompletionResponse(true, true, null));

        mvc.perform(post(URL).header("X-Guest-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closed").value(true));
        verify(completionService).complete(eq(GUEST), argThat(r -> r.kernel().equals("6.8.0-41-generic")
                && r.osPrettyName().equals("Ubuntu 24.04.1 LTS")));
    }

    @Test
    @DisplayName("완료 400 — kernel 빈 값은 필드 메시지, 서비스를 부르지 않는다")
    void complete_blankKernel400() throws Exception {
        mvc.perform(post(URL).header("X-Guest-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("6.8.0-41-generic", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='kernel')]").exists());
        verify(completionService, never()).complete(any(), any());
    }

    @Test
    @DisplayName("오류 보고 200 — stage · logTail 이 서비스에 그대로 가고 closed 를 돌려준다, 중복은 closed:false")
    void installFailed_closed() throws Exception {
        given(completionService.reportInstallerError(eq(GUEST), any())).willReturn(new OsInstallCompletionResponse(true, false, null));
        mvc.perform(post(FAILED_URL).header("X-Guest-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"autoinstall\",\"logTail\":\"curtin: disk not found\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closed").value(true));
        verify(completionService).reportInstallerError(eq(GUEST), argThat(r -> r.stage().equals("autoinstall")
                && r.logTail().equals("curtin: disk not found")));

        given(completionService.reportInstallerError(eq(GUEST), any())).willReturn(new OsInstallCompletionResponse(false, false, null));
        mvc.perform(post(FAILED_URL).header("X-Guest-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closed").value(false));
    }

    @Test
    @DisplayName("오류 보고 400 — logTail 4,001 자는 필드 메시지, 서비스를 부르지 않는다")
    void installFailed_tooLong400() throws Exception {
        mvc.perform(post(FAILED_URL).header("X-Guest-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"logTail\":\"" + "x".repeat(4001) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='logTail')]").exists());
        verify(completionService, never()).reportInstallerError(any(), any());
    }

    @Test
    @DisplayName("401 — 게스트 principal 없음(두 창구)")
    void noGuest401() throws Exception {
        GuestTestSupport.clear();
        mvc.perform(post(URL).header("X-Guest-Token", "deadbeef").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(FAILED_URL).header("X-Guest-Token", "deadbeef").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("교차 검증 CV-9 — 완료 보고 409: 미진행 · 커서 phase 불일치 · 열린 행 없음 세 경우 모두 Conflict(RHEL 짝과 같은 범주)")
    void complete_rejected409() throws Exception {
        UUID id = UUID.randomUUID();
        for (AgentReportRejectedException ex : rejections(id)) {
            given(completionService.complete(eq(GUEST), any())).willThrow(ex);
            mvc.perform(post(URL).header("X-Guest-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(UserFacingMessage.withoutInternalIds(ex.getMessage())));
        }
    }

    @Test
    @DisplayName("409 — 오류 보고도 미진행 · 커서 phase 불일치 · 열린 행 없음 세 경우 모두 Conflict")
    void installFailed_rejected409() throws Exception {
        UUID id = UUID.randomUUID();
        for (AgentReportRejectedException ex : rejections(id)) {
            given(completionService.reportInstallerError(eq(GUEST), any())).willThrow(ex);
            mvc.perform(post(FAILED_URL).header("X-Guest-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(UserFacingMessage.withoutInternalIds(ex.getMessage())));
        }
    }

    private static AgentReportRejectedException[] rejections(UUID id) {
        return new AgentReportRejectedException[]{
                AgentReportRejectedException.notProvisioning(id),
                AgentReportRejectedException.phaseMismatch(id, ProvisioningPhaseStep.OS_INSTALLING, ProvisioningPhaseStep.RAID_APPLYING),
                AgentReportRejectedException.noOpenStep(id, ProvisioningPhaseStep.OS_INSTALLING)};
    }
}
