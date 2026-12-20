package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.execution.engine.firmware.IdentityCheck;
import com.example.serverprovision.execution.exception.DisruptiveActionRejectedException;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.service.GuestPowerControlService;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.global.redfish.RedfishResetType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 전원 제어 XHR 통합. 실패도 결과 타입이라 2xx 이고, 4xx 는 게스트 404, 요청 형식 400, 막힌 상태의 직접 요청 409 뿐임을
 * HTTP 계층에서 고정한다. 차단 판정과 BMC 신원 대조는 {@code GuestPowerControlServiceTest} 가 본다.
 */
@WebMvcTest(controllers = GuestServerPowerRestController.class)
class GuestServerPowerRestControllerTest {

    private static final UUID ID = UUID.fromString("6a3f8a34-0000-0000-0000-000000000001");

    @Autowired MockMvc mvc;
    @MockitoBean GuestPowerControlService powerControlService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static String resetBody(String type) {
        return "{\"resetType\": \"" + type + "\"}";
    }

    @Test
    @DisplayName("GET /power — 200 + kind · powerState · message")
    void state_returns200() throws Exception {
        given(powerControlService.state(ID)).willReturn(
                PowerControlResult.sent(RedfishPowerState.ON, "현재 전원 상태: 켜짐"));

        mvc.perform(get("/provisioning/server/{id}/power", ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("SENT"))
                .andExpect(jsonPath("$.powerState").value("ON"))
                .andExpect(jsonPath("$.message").value("현재 전원 상태: 켜짐"));
    }

    @Test
    @DisplayName("GET /power — 없는 게스트는 404")
    void state_unknownGuest_returns404() throws Exception {
        given(powerControlService.state(ID)).willThrow(new GuestServerNotFoundException(ID));
        mvc.perform(get("/provisioning/server/{id}/power", ID).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /power/reset — 200, 보낸 결과를 그대로 나른다")
    void reset_returns200() throws Exception {
        given(powerControlService.reset(ID, RedfishResetType.FORCE_OFF)).willReturn(
                PowerControlResult.sent(RedfishPowerState.OFF, "강제 끄기 명령을 보냈습니다."));

        mvc.perform(post("/provisioning/server/{id}/power/reset", ID)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(resetBody("FORCE_OFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("SENT"))
                .andExpect(jsonPath("$.powerState").value("OFF"));
    }

    @Test
    @DisplayName("POST /power/reset — 명령의 응답을 잃은 결과는 200 의 실패에 응답 상실 표시가 실린다(HF58)")
    void reset_responseLost_returns200WithMark() throws Exception {
        given(powerControlService.reset(ID, RedfishResetType.GRACEFUL_SHUTDOWN)).willReturn(
                PowerControlResult.commandResponseLost());

        mvc.perform(post("/provisioning/server/{id}/power/reset", ID)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(resetBody("GRACEFUL_SHUTDOWN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("FAILED"))
                .andExpect(jsonPath("$.responseLost").value(true))
                .andExpect(jsonPath("$.message").value(containsString("응답을 받지 못했습니다")));
    }

    @Test
    @DisplayName("POST /power/reset — BMC 신원이 맞지 않아 보내지 않은 것도 200 의 실패 결과다")
    void reset_identityRefused_returns200Failed() throws Exception {
        given(powerControlService.reset(ID, RedfishResetType.FORCE_RESTART)).willReturn(
                PowerControlResult.failed(null, IdentityCheck.mismatched().refusalReason()));

        mvc.perform(post("/provisioning/server/{id}/power/reset", ID)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(resetBody("FORCE_RESTART")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("FAILED"))
                .andExpect(jsonPath("$.responseLost").value(false))
                .andExpect(jsonPath("$.powerState").doesNotExist())
                .andExpect(jsonPath("$.message").value("응답한 장비의 보드 시리얼이 이 서버와 다릅니다."));
    }

    @Test
    @DisplayName("POST /power/reset — BMC 가 없는 게스트는 200 의 지원 안 함 결과다")
    void reset_unsupported_returns200() throws Exception {
        given(powerControlService.reset(ID, RedfishResetType.ON)).willReturn(PowerControlResult.unsupported());

        mvc.perform(post("/provisioning/server/{id}/power/reset", ID)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(resetBody("ON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("UNSUPPORTED"))
                .andExpect(jsonPath("$.message").value(containsString("BMC 미검출")));
    }

    @Test
    @DisplayName("POST /power/reset — 화면이 버튼을 막는 상태의 직접 요청은 409 이고 사유가 본문에 있다")
    void reset_blocked_rejected409() throws Exception {
        given(powerControlService.reset(ID, RedfishResetType.FORCE_OFF)).willThrow(
                new DisruptiveActionRejectedException(ID, "회수된 서버는 전원을 조작할 수 없습니다."));

        mvc.perform(post("/provisioning/server/{id}/power/reset", ID)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(resetBody("FORCE_OFF")))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("회수된 서버는 전원을 조작할 수 없습니다")));
    }

    @Test
    @DisplayName("POST /power/reset — PowerCycle 은 400(폴백 전용) · resetType 누락 400 — 서비스 미호출")
    void reset_rejectsPowerCycleAndMissing() throws Exception {
        mvc.perform(post("/provisioning/server/{id}/power/reset", ID)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(resetBody("POWER_CYCLE")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'screenAllowed')]").exists());

        mvc.perform(post("/provisioning/server/{id}/power/reset", ID)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'resetType')]").exists());
        verifyNoInteractions(powerControlService);
    }

    @Test
    @DisplayName("POST /power/reset — 없는 게스트는 404")
    void reset_unknownGuest_returns404() throws Exception {
        given(powerControlService.reset(ID, RedfishResetType.ON)).willThrow(new GuestServerNotFoundException(ID));
        mvc.perform(post("/provisioning/server/{id}/power/reset", ID)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(resetBody("ON")))
                .andExpect(status().isNotFound());
    }
}
