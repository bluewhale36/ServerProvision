package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.support.FixedClockTestConfig;
import org.springframework.context.annotation.Import;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.exception.ProvisioningMarkFailedRejectedException;
import com.example.serverprovision.execution.exception.ProvisioningRetryRejectedException;
import com.example.serverprovision.execution.service.GuestServerCommandService;
import com.example.serverprovision.execution.service.GuestServerQueryService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentCommandService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentQueryService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentStartService;
import com.example.serverprovision.provisioning.assignment.service.ProvisioningStartBlocks;
import com.example.serverprovision.provisioning.assignment.service.StartBlockVerdict;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
import com.example.serverprovision.provisioning.group.service.GuestServerGroupQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.BDDMockito.willThrow;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E1-2 CP4 — 운영자 액션 2종(수동 실패 전환 · 재시도, DEC-4)의 HTTP 계층 검증. Mocking 은 Service 까지 —
 * 신규 예외({@code ProvisioningMarkFailedRejectedException}/{@code ProvisioningRetryRejectedException})의
 * 409 매핑과 404 forging 이 실경로다(테스트 규율 — 신규 예외는 실트리거 시나리오 동반).
 */
@Import(FixedClockTestConfig.class)
@WebMvcTest(controllers = GuestServerController.class)
class GuestServerControllerActionTest {

    @Autowired MockMvc mvc;

    @MockitoBean GuestServerQueryService queryService;

    @MockitoBean com.example.serverprovision.execution.service.GuestPowerControlService guestPowerControlService;
    @MockitoBean GuestServerCommandService commandService;
    // U3-1 — 컨트롤러 신규 협력자(할당 스냅샷). 본 액션(mark-failed·retry)은 소비하지 않으나 컨텍스트 로드에 필요.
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

    // ==== 성공 (PRG) ==================================================

    @Test
    @DisplayName("POST /{id}/mark-failed — 302 PRG (무보고 침묵의 운영자 판단 실패 처리)")
    void markFailed_redirects() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/provisioning/server/{id}/mark-failed", id))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/provisioning/server/" + id));
        verify(commandService).markFailedManually(id);
    }

    @Test
    @DisplayName("POST /{id}/retry — 302 PRG (실패 신호 해제 후 커서 유지 재개)")
    void retry_redirects() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/provisioning/server/{id}/retry", id))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/provisioning/server/" + id));
        verify(commandService).retry(id);
    }

    @Test
    @DisplayName("POST /{id}/retry-boot — 재시도를 접수한 뒤 전원 서비스를 부르고 결과를 flash 로 알린다(302 PRG)")
    void retryBoot_retriesThenPowers() throws Exception {
        UUID id = UUID.randomUUID();
        given(guestPowerControlService.powerOnOrRestart(id)).willReturn(
                com.example.serverprovision.global.redfish.PowerControlResult.sent(
                        com.example.serverprovision.global.redfish.RedfishPowerState.ON, "재시작(ForceRestart) 발행"));

        mvc.perform(post("/provisioning/server/{id}/retry-boot", id))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/provisioning/server/" + id))
                .andExpect(flash().attribute("flashMessage", org.hamcrest.Matchers.containsString("재시도")))
                .andExpect(flash().attribute("flashTone", "n-alert-success"));
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(commandService, guestPowerControlService);
        order.verify(commandService).retryBeforePowerOn(id);
        order.verify(guestPowerControlService).powerOnOrRestart(id);
    }

    @Test
    @DisplayName("POST /{id}/retry-boot — BMC 신원이 맞지 않으면 재시도는 접수되고 빨간 알림이 사유를 말한다")
    void retryBoot_identityMismatch_dangerNoticeWithReason() throws Exception {
        UUID id = UUID.randomUUID();
        given(guestPowerControlService.powerOnOrRestart(id)).willReturn(
                com.example.serverprovision.global.redfish.PowerControlResult.failed(null,
                        com.example.serverprovision.execution.engine.firmware.IdentityCheck.mismatched().refusalReason()));

        mvc.perform(post("/provisioning/server/{id}/retry-boot", id))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("flashMessage", org.hamcrest.Matchers.containsString(
                        "응답한 장비의 보드 시리얼이 이 서버와 다릅니다. 서버를 직접 켜거나")))
                .andExpect(flash().attribute("flashTone", "n-alert-danger"));
        org.mockito.Mockito.verify(commandService).retryBeforePowerOn(id);
    }

    @Test
    @DisplayName("POST /{id}/retry-boot — 없는 서버는 404")
    void retryBoot_unknown_notFound() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(new GuestServerNotFoundException(id)).given(commandService).retryBeforePowerOn(id);
        mvc.perform(post("/provisioning/server/{id}/retry-boot", id))
                .andExpect(status().isNotFound());
        org.mockito.Mockito.verifyNoInteractions(guestPowerControlService);
    }

    // ==== 409 — UI 1차 차단을 우회한 direct POST 안전망 =================

    @Test
    @DisplayName("mark-failed — 진행 중 아님(미개시·완주·회수) → 409")
    void markFailed_notProvisioning_conflict() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningMarkFailedRejectedException.notProvisioning(id))
                .given(commandService).markFailedManually(id);
        mvc.perform(post("/provisioning/server/{id}/mark-failed", id))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("retry — 실패 상태 아님 → 409")
    void retry_notFailed_conflict() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningRetryRejectedException.notFailed(id))
                .given(commandService).retry(id);
        mvc.perform(post("/provisioning/server/{id}/retry", id))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("retry — 펌웨어 flash 실패 차단(retryBlocked SSOT — 벽돌 리스크) → 409")
    void retry_firmwareBlocked_conflict() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningRetryRejectedException.firmwareBlocked(id, ProvisioningPhaseStep.BIOS_UPDATING))
                .given(commandService).retry(id);
        mvc.perform(post("/provisioning/server/{id}/retry", id))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("E4-1-b-7 retry — OS 설정 실패 차단 → 409")
    void retry_osSettingBlocked_conflict() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningRetryRejectedException.blocked(id, com.example.serverprovision.execution.enums.RetryBlock.OS_SETTING_APPLIED))
                .given(commandService).retry(id);
        mvc.perform(post("/provisioning/server/{id}/retry", id))
                .andExpect(status().isConflict());
    }

    // ==== 404 ========================================================

    @Test
    @DisplayName("없는 서버 id — mark-failed·retry 모두 404")
    void unknownServer_notFound() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(new GuestServerNotFoundException(id)).given(commandService).markFailedManually(id);
        willThrow(new GuestServerNotFoundException(id)).given(commandService).retry(id);

        mvc.perform(post("/provisioning/server/{id}/mark-failed", id)).andExpect(status().isNotFound());
        mvc.perform(post("/provisioning/server/{id}/retry", id)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HF44 retry — 굽지 못한 펌웨어 실패 차단 → 409")
    void retry_firmwareNotFlashedBlocked_conflict() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(ProvisioningRetryRejectedException.blocked(id, com.example.serverprovision.execution.enums.RetryBlock.FIRMWARE_NOT_FLASHED))
                .given(commandService).retry(id);
        mvc.perform(post("/provisioning/server/{id}/retry", id))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("HF48-1 mark-failed — 굽기 명령을 보낸 뒤의 직접 요청은 409")
    void markFailed_whileFlashing_conflict() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(new com.example.serverprovision.execution.exception.DisruptiveActionRejectedException(id))
                .given(commandService).markFailedManually(id);
        mvc.perform(post("/provisioning/server/{id}/mark-failed", id))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("펌웨어를 굽는 중에는 이 조작을 할 수 없습니다")));
    }

    @Test
    @DisplayName("HF48-1 mark-failed — 워커가 같은 때 착수해 진행 기록의 버전이 어긋나면 409")
    void markFailed_versionConflict_conflict() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(new org.springframework.orm.ObjectOptimisticLockingFailureException(
                com.example.serverprovision.execution.entity.ProvisioningProgress.class, id))
                .given(commandService).markFailedManually(id);
        mvc.perform(post("/provisioning/server/{id}/mark-failed", id))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("HF48-1 decommission — 굽기 명령을 보낸 뒤의 직접 요청과 버전 충돌은 409")
    void decommission_whileFlashingOrVersionConflict_conflict() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(new com.example.serverprovision.execution.exception.DisruptiveActionRejectedException(id))
                .given(commandService).decommission(id);
        mvc.perform(post("/provisioning/server/{id}/decommission", id))
                .andExpect(status().isConflict());

        willThrow(new org.springframework.orm.ObjectOptimisticLockingFailureException(
                com.example.serverprovision.execution.entity.ProvisioningProgress.class, id))
                .given(commandService).decommission(id);
        mvc.perform(post("/provisioning/server/{id}/decommission", id))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("HF48-1 retry-boot — 펌웨어 업데이트 단계의 실패에 직접 요청하면 409 이고 전원 명령을 보내지 않는다")
    void retryBoot_firmwareFailure_conflictWithoutPower() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(new com.example.serverprovision.execution.exception.DisruptiveActionRejectedException(id,
                com.example.serverprovision.execution.entity.ProvisioningProgress.RETRY_BOOT_BLOCK_REASON))
                .given(commandService).retryBeforePowerOn(id);
        mvc.perform(post("/provisioning/server/{id}/retry-boot", id))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("재시도한 뒤 전원을 직접 켤 수 없습니다")));
        org.mockito.Mockito.verifyNoInteractions(guestPowerControlService);
    }
}
