package com.example.serverprovision.execution.asset.controller;

import com.example.serverprovision.execution.asset.dto.response.DiagnosticAssetGateResponse;
import com.example.serverprovision.execution.asset.dto.response.SystemAssetOverviewResponse;
import com.example.serverprovision.execution.asset.enums.DiagnosticAsset;
import com.example.serverprovision.execution.asset.service.DiagnosticAssetActivationService;
import com.example.serverprovision.execution.asset.service.DiagnosticAssetIntegrityService;
import com.example.serverprovision.execution.asset.service.DiagnosticAssetVersionService;
import com.example.serverprovision.execution.asset.service.SealedFileInspector;
import com.example.serverprovision.execution.asset.service.SystemAssetDashboardService;
import com.example.serverprovision.global.history.AssetHistorySettingsService;
import com.example.serverprovision.global.history.dto.response.AssetHistorySettingsResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import java.util.List;

import static com.example.serverprovision.execution.asset.controller.DiagnosticAssetTestFixtures.vmlinuz;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 시스템 자산의 등급 가드(HF77). 봉인과 진단 자산의 교체, 되돌리기는 최고 관리자만 한다. 관리자 등급의 직접 요청이 403 이고
 * 서비스에 닿지 않는 것, 같은 화면의 다른 요청(화면 열기, 보존 개수 저장, 다시 확인)은 막지 않는 것을 고정한다.
 * 판정은 경로에 건 가드라 핸들러가 늘어도 빠지지 않는다.
 */
@WebMvcTest(controllers = {SystemAssetController.class, DiagnosticAssetController.class})
@WithMockUser(roles = {"ADMIN", "USER"})
class SystemAssetGuardFlowTest {

    private static final String SEAL_DENIED = "무결성 봉인은 최고 관리자만 할 수 있습니다.";
    private static final String REPLACE_DENIED = "진단 자산의 교체와 되돌리기는 최고 관리자만 할 수 있습니다.";

    @Autowired MockMvc mvc;
    @MockitoBean SystemAssetDashboardService dashboardService;
    @MockitoBean AssetHistorySettingsService settingsService;
    @MockitoBean SealedFileInspector sealedFileInspector;
    @MockitoBean DiagnosticAssetIntegrityService integrityService;
    @MockitoBean DiagnosticAssetActivationService activationService;
    @MockitoBean DiagnosticAssetVersionService versionService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private void expectDenied(AbstractMockHttpServletRequestBuilder<?> request, String message) throws Exception {
        mvc.perform(request.accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString(message)));
    }

    @Test
    @DisplayName("403: 구획 봉인. 있는 구획과 없는 구획 이름 모두 등급에서 먼저 막힌다")
    void sealDenied() throws Exception {
        expectDenied(post("/system/asset/DIAGNOSTIC/seal"), SEAL_DENIED);
        expectDenied(post("/system/asset/TFTP/seal"), SEAL_DENIED);
        expectDenied(post("/system/asset/NOPE/seal"), SEAL_DENIED);
        verify(dashboardService, never()).seal(any());
    }

    @Test
    @DisplayName("403: 진단 자산의 교체와 되돌리기")
    void replaceAndRollbackDenied() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "vmlinuz-lts", "application/octet-stream", "x".getBytes());
        expectDenied(multipart("/system/diagnostic-asset/{slot}/replace", "VMLINUZ").file(file), REPLACE_DENIED);
        expectDenied(post("/system/diagnostic-asset/{slot}/versions/{id}/rollback", "VMLINUZ", 3), REPLACE_DENIED);
        verifyNoInteractions(activationService);
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("403: 사용자 등급도 같다")
    void userDenied() throws Exception {
        expectDenied(post("/system/asset/DIAGNOSTIC/seal"), SEAL_DENIED);
        expectDenied(post("/system/diagnostic-asset/{slot}/versions/{id}/rollback", "VMLINUZ", 3), REPLACE_DENIED);
        verify(dashboardService, never()).seal(any());
        verifyNoInteractions(activationService);
    }

    @Test
    @DisplayName("막지 않는 것: 화면 셋을 여는 GET, 보존 개수 저장, 다시 확인은 관리자 등급도 된다")
    void othersPass() throws Exception {
        given(dashboardService.loadOverview(any())).willReturn(new SystemAssetOverviewResponse(List.of(), 0, 0, SEAL_DENIED));
        given(settingsService.getRetentionCount()).willReturn(3);
        given(settingsService.current()).willReturn(new AssetHistorySettingsResponse(3, null));
        given(integrityService.loadSlot(DiagnosticAsset.VMLINUZ)).willReturn(vmlinuz());
        given(integrityService.loadGate(any(), any())).willReturn(new DiagnosticAssetGateResponse(REPLACE_DENIED, REPLACE_DENIED, true, null));

        mvc.perform(get("/system/asset")).andExpect(status().isOk());
        mvc.perform(get("/system/asset/settings")).andExpect(status().isOk());
        mvc.perform(get("/system/diagnostic-asset/{slot}", "VMLINUZ")).andExpect(status().isOk());
        mvc.perform(post("/system/asset/settings").param("retentionCount", "5")).andExpect(status().is3xxRedirection());
        mvc.perform(post("/system/asset/recheck")).andExpect(status().is3xxRedirection());
        verify(settingsService).update(5);
        verify(sealedFileInspector).invalidateHashCache();
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("최고 관리자는 봉인, 교체, 되돌리기가 서비스에 닿는다")
    void superAdminPasses() throws Exception {
        given(dashboardService.seal("TFTP")).willReturn(new com.example.serverprovision.execution.asset.dto.SealResult(1, 0, List.of()));
        MockMultipartFile file = new MockMultipartFile("file", "vmlinuz-lts", "application/octet-stream", "x".getBytes());

        mvc.perform(post("/system/asset/TFTP/seal")).andExpect(status().is3xxRedirection());
        mvc.perform(multipart("/system/diagnostic-asset/{slot}/replace", "VMLINUZ").file(file)).andExpect(status().is3xxRedirection());
        mvc.perform(post("/system/diagnostic-asset/{slot}/versions/{id}/rollback", "VMLINUZ", 3)).andExpect(status().is3xxRedirection());
        verify(dashboardService).seal("TFTP");
        verify(activationService).replace(any(), any());
        verify(activationService).rollback(DiagnosticAsset.VMLINUZ, 3L);
    }
}
