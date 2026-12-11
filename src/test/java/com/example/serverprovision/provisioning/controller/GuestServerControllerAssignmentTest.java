package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.support.FixedClockTestConfig;
import org.springframework.context.annotation.Import;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.service.GuestServerCommandService;
import com.example.serverprovision.execution.service.GuestServerQueryService;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentResponse;
import com.example.serverprovision.provisioning.assignment.exception.DuplicateActiveAssignmentException;
import com.example.serverprovision.provisioning.assignment.service.AssignmentCommandService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentQueryService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentStartService;
import com.example.serverprovision.provisioning.assignment.service.ProvisioningStartBlocks;
import com.example.serverprovision.provisioning.assignment.service.StartBlockVerdict;
import com.example.serverprovision.provisioning.setting.exception.DefinitionNotAssignableException;
import com.example.serverprovision.provisioning.setting.exception.SettingNotFoundException;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
import com.example.serverprovision.provisioning.group.service.GuestServerGroupQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * U3-1 CP4 — 세팅 정의서 할당 엔드포인트(XHR JSON)의 HTTP 계층 검증. Mocking 은 Service 단까지 —
 * 컨트롤러 {@code @ResponseBody} + advice(ApiExceptionHandler) 의 2xx/400/404/409 매핑이 실경로다.
 * 신규 예외({@code DuplicateActiveAssignmentException} · U3-2-b 의 {@code DefinitionNotAssignableException})
 * 는 각각 409 시나리오가 실트리거한다(테스트 규율).
 */
@Import(FixedClockTestConfig.class)
@WebMvcTest(controllers = GuestServerController.class)
class GuestServerControllerAssignmentTest {

    @Autowired MockMvc mvc;

    @MockitoBean GuestServerQueryService queryService;

    @MockitoBean com.example.serverprovision.global.redfish.RedfishPowerService redfishPowerService;   // HF15-1 — [재시도 후 네트워크 부팅]
    @MockitoBean GuestServerCommandService commandService;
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

    private static final Long DEF_ID = 5L;

    private String url(UUID id) {
        return "/provisioning/server/" + id + "/assignment";
    }

    // ==== 성공 2xx ====================================================

    @Test
    @DisplayName("POST /assignment — 할당 성공 200 + 도출 ownedPhases 바디")
    void assign_success_returnsOwnedPhases() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID))).willReturn(
                new AssignmentResponse(1L, DEF_ID, "web-standard",
                        List.of(ProvisioningPhase.FIRMWARE_SETTING, ProvisioningPhase.OS_INSTALLING)));

        mvc.perform(post(url(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignmentId").value(1))
                .andExpect(jsonPath("$.definitionName").value("web-standard"))
                .andExpect(jsonPath("$.ownedPhases[0]").value("FIRMWARE_SETTING"))
                .andExpect(jsonPath("$.ownedPhases[1]").value("OS_INSTALLING"));
    }

    // ==== 400 — Bean Validation ======================================

    @Test
    @DisplayName("POST /assignment — definitionId 누락 → 400 + 필드 에러")
    void assign_missingDefinitionId_returns400() throws Exception {
        UUID id = UUID.randomUUID();

        mvc.perform(post(url(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("definitionId"));
    }

    // ==== 404 ========================================================

    @Test
    @DisplayName("POST /assignment — 없는 게스트 → 404")
    void assign_guestNotFound_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID)))
                .willThrow(new GuestServerNotFoundException(id));

        mvc.perform(post(url(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /assignment — 없는 정의서 → 404")
    void assign_definitionNotFound_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID)))
                .willThrow(new SettingNotFoundException(DEF_ID));

        mvc.perform(post(url(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /assignment — soft-deleted 정의서 direct POST → 404 (활성 전용 로드, U3-2-b DEC-G)")
    void assign_softDeletedDefinition_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        // 삭제된 정의서는 드롭다운에 없다 — 옛 화면/직접 호출로 밀어 넣어도 부재와 같은 404 로 끊긴다.
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID)))
                .willThrow(new SettingNotFoundException(DEF_ID));

        mvc.perform(post(url(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /assignment — deprecated 정의서는 할당 성공 200 (사용 중단 권고는 차단이 아니다)")
    void assign_deprecatedDefinition_returns200() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID))).willReturn(
                new AssignmentResponse(2L, DEF_ID, "legacy-standard",
                        List.of(ProvisioningPhase.FIRMWARE_SETTING)));

        mvc.perform(post(url(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.definitionName").value("legacy-standard"));
    }

    // ==== 409 — 활성 유일성(신규 예외 실트리거) =======================

    @Test
    @DisplayName("POST /assignment — 이미 활성 할당(direct POST) → 409")
    void assign_duplicateActive_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID)))
                .willThrow(new DuplicateActiveAssignmentException(id));

        mvc.perform(post(url(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST /assignment — 비활성 정의서 direct POST → 409 (신규 예외 실트리거, U3-2-b DEC-G)")
    void assign_disabledDefinition_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        // UI 는 비활성 정의서를 드롭다운에서 빼 1차 차단한다 — 이 경로는 direct POST · stale 화면 안전망.
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID)))
                .willThrow(new DefinitionNotAssignableException(
                        DEF_ID, "비활성화된 정의서는 할당할 수 없습니다. 활성화한 뒤 다시 시도하십시오."));

        mvc.perform(post(url(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isConflict());
    }
}
