package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.support.FixedClockTestConfig;
import org.springframework.context.annotation.Import;
import com.example.serverprovision.execution.service.GuestServerCommandService;
import com.example.serverprovision.execution.service.GuestServerQueryService;
import com.example.serverprovision.provisioning.assignment.exception.DefinitionHardwareMismatchException;
import com.example.serverprovision.provisioning.assignment.exception.ServerNotAssignableException;
import com.example.serverprovision.provisioning.assignment.service.AssignmentCommandService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentQueryService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentStartService;
import com.example.serverprovision.provisioning.assignment.service.ProvisioningStartBlocks;
import com.example.serverprovision.provisioning.assignment.service.StartBlockVerdict;
import com.example.serverprovision.provisioning.group.service.GuestServerGroupQueryService;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * U3-5-a CP4 — 할당 가능성 가드의 HTTP 계층 검증.
 *
 * <p>신규 예외 둘({@link ServerNotAssignableException} · {@link DefinitionHardwareMismatchException})이
 * <b>advice 를 실제로 통과해</b> 409 로 나가는지를 본다. 둘 다 advice 에 명시 등록하지 않았고 상위 타입
 * 핸들러가 {@code @ResponseStatus} 를 계층 탐색으로 읽어 흡수하도록 두었으므로, 그 가정이 맞는지를
 * 확인하는 것이 이 테스트의 존재 이유다 — 과거 {@code MissingFilenameException} 이 500 으로 새던 사고가
 * 이 규율의 출처다.</p>
 *
 * <p>Mocking 은 Service 단까지다. 컨트롤러의 {@code @ResponseBody} 와 advice 매핑은 실경로로 실행된다.</p>
 */
@Import(FixedClockTestConfig.class)
@WebMvcTest(controllers = GuestServerController.class)
class GuestServerControllerEligibilityTest {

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
    @MockitoBean GuestServerGroupQueryService groupQueryService;
    @MockitoBean com.example.serverprovision.execution.service.GuestServerLookupService lookupService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static final Long DEF_ID = 5L;
    private static final String BOARD_MISMATCH =
            "본 게스트 서버의 메인보드(X11SPM)와 정의서의 메인보드(MS03-CE0)가 호환되지 않습니다.";
    private static final String DECOMMISSIONED = "회수된 서버에는 세팅 정의서를 할당할 수 없습니다.";

    private String assignUrl(UUID id) {
        return "/provisioning/server/" + id + "/assignment";
    }

    private String reassignUrl(UUID id) {
        return "/provisioning/server/" + id + "/assignment/reassign";
    }

    // ==== 409 — 회수된 서버 ============================================

    @Test
    @DisplayName("POST /assignment — 회수된 서버 direct POST → 409 + 사유")
    void assign_decommissionedServer_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID)))
                .willThrow(new ServerNotAssignableException(id, DECOMMISSIONED));

        mvc.perform(post(assignUrl(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(DECOMMISSIONED));
    }

    @Test
    @DisplayName("POST /assignment/reassign — 회수된 서버 direct POST → 409")
    void reassign_decommissionedServer_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.reassign(eq(id), eq(DEF_ID)))
                .willThrow(new ServerNotAssignableException(id, DECOMMISSIONED));

        mvc.perform(post(reassignUrl(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isConflict());
    }

    // ==== 409 — 하드웨어 불일치 ========================================

    @Test
    @DisplayName("POST /assignment — 잠긴 선택지를 직접 실어 보내면 409 + 요구 보드와 실제 보드를 함께 알린다")
    void assign_hardwareMismatch_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID)))
                .willThrow(new DefinitionHardwareMismatchException(id, BOARD_MISMATCH));

        mvc.perform(post(assignUrl(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(BOARD_MISMATCH));
    }

    @Test
    @DisplayName("POST /assignment/reassign — 하드웨어 불일치 direct POST → 409")
    void reassign_hardwareMismatch_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.reassign(eq(id), eq(DEF_ID)))
                .willThrow(new DefinitionHardwareMismatchException(id, BOARD_MISMATCH));

        mvc.perform(post(reassignUrl(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isConflict());
    }

    // ==== 409 — RAID 카드 불일치(R20) ==================================

    private static final String RAID_CARD_MISMATCH =
            "본 게스트 서버의 RAID 카드(SAS3008, 1458:3008)와 정의서의 RAID 카드(MegaRAID 9361-8i, 1000:9361)가 호환되지 않습니다.";

    @Test
    @DisplayName("R20 POST /assignment — 카드가 맞지 않는 정의서를 직접 실어 보내면 409 + 지정 · 감지 카드를 함께 알린다")
    void assign_raidCardMismatch_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID)))
                .willThrow(new DefinitionHardwareMismatchException(id, RAID_CARD_MISMATCH));

        mvc.perform(post(assignUrl(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(RAID_CARD_MISMATCH));
    }

    @Test
    @DisplayName("R20 POST /assignment/reassign — 카드 불일치 direct POST → 409 + 같은 사유")
    void reassign_raidCardMismatch_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentCommandService.reassign(eq(id), eq(DEF_ID)))
                .willThrow(new DefinitionHardwareMismatchException(id, RAID_CARD_MISMATCH));

        mvc.perform(post(reassignUrl(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(RAID_CARD_MISMATCH));
    }

    // ==== 409: BIOS 설정을 이 서버에 적용할 수 없음 ===================================

    @Test
    @DisplayName("POST /assignment: 템플릿이 구울 BIOS 펌웨어를 기준이나 호환으로 두지 않는 정의서를 직접 보내면 409 와 사유")
    void assign_biosSettingNotApplicable_returns409() throws Exception {
        UUID id = UUID.randomUUID();
        String reason = "BIOS 세팅 템플릿(MD72-HB3 공장 표준 세팅)이 구울 BIOS 펌웨어(F44)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";
        given(assignmentCommandService.assign(eq(id), eq(DEF_ID)))
                .willThrow(new com.example.serverprovision.provisioning.assignment.exception.BiosSettingNotApplicableException(id, reason));

        mvc.perform(post("/provisioning/server/{id}/assignment", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":5}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(reason));
    }
}
