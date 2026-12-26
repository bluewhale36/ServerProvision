package com.example.serverprovision.execution.asset.controller;

import com.example.serverprovision.execution.asset.dto.response.AssetVersionView;
import com.example.serverprovision.execution.asset.dto.response.DiagnosticAssetGateResponse;
import com.example.serverprovision.execution.asset.enums.DiagnosticAsset;
import com.example.serverprovision.execution.asset.service.DiagnosticAssetActivationService;
import com.example.serverprovision.execution.asset.service.DiagnosticAssetIntegrityService;
import com.example.serverprovision.execution.asset.service.DiagnosticAssetVersionService;
import com.example.serverprovision.global.history.AssetHistorySettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static com.example.serverprovision.execution.asset.controller.DiagnosticAssetTestFixtures.apkovl;
import static com.example.serverprovision.execution.asset.controller.DiagnosticAssetTestFixtures.vmlinuz;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesRegex;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * E1-I-2-b-2 재구성 CP4 — 자산 상세 페이지의 HTTP 계층 검증. 교체 가능 슬롯(버전 이력·롤백)과 비교체 슬롯
 * (읽기전용), 그리고 없는 슬롯 이름(forging)의 404 를 검증한다. 상세는 {@code loadSlot} 으로 단일 슬롯만 얻는다.
 */
@WebMvcTest(controllers = DiagnosticAssetController.class)
class DiagnosticAssetControllerDetailTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    DiagnosticAssetIntegrityService integrityService;
    @MockitoBean
    DiagnosticAssetActivationService activationService;
    @MockitoBean
    DiagnosticAssetVersionService versionService;
    @MockitoBean
    AssetHistorySettingsService settingsService;
    @MockitoBean
    JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @BeforeEach
    void stubDetailRender() {
        given(integrityService.loadGate(any(), any())).willReturn(new DiagnosticAssetGateResponse(null, null, false, null));
        given(integrityService.loadSlot(DiagnosticAsset.VMLINUZ)).willReturn(vmlinuz());
        given(integrityService.loadSlot(DiagnosticAsset.APKOVL)).willReturn(apkovl());
        given(versionService.listVersions(DiagnosticAsset.VMLINUZ)).willReturn(
                List.of(new AssetVersionView(1L, "2026-07-25 00:00:00", "13.0 MB", "abcdef012345")));
    }

    @Test
    @DisplayName("GET /{slot} — 교체 가능 슬롯 상세 200 (slot·versions·gate)")
    void detail_replaceable_ok() throws Exception {
        mvc.perform(get("/system/diagnostic-asset/{slot}", "VMLINUZ"))
                .andExpect(status().isOk())
                .andExpect(view().name("system/diagnostic-asset/detail"))
                .andExpect(model().attributeExists("slot", "versions", "gate"));
    }

    /** R21-1 — 교체의 막힌 사유는 버튼 아래 글자, 되돌리기는 모든 행이 같은 사유라 표 위에 한 번만 보인다. title 은 없다. */
    @Test
    @DisplayName("GET /{slot} — 서빙 비활성: 교체 사유는 감싸개, 되돌리기 사유는 표 위 한 줄, title 없음, 맨 위 판 없음")
    void detail_servingInactive_reasonsVisibleOnce() throws Exception {
        given(integrityService.loadGate(any(), any())).willReturn(new DiagnosticAssetGateResponse(
                null, "서빙이 비활성이라 교체할 수 없습니다.", true, "서빙이 비활성이라 되돌릴 수 없습니다."));
        mvc.perform(get("/system/diagnostic-asset/{slot}", "VMLINUZ"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesRegex("(?s).*data-tooltip=\"서빙이 비활성이라 교체할 수 없습니다.\">\\s*<button[^>]*disabled[^>]*>교체</button>.*")))
                .andExpect(content().string(containsString("<p class=\"n-hint\">서빙이 비활성이라 되돌릴 수 없습니다.</p>")))
                .andExpect(content().string(matchesRegex("(?s).*<button[^>]*disabled[^>]*>되돌리기</button>.*")))
                .andExpect(content().string(not(containsString("n-alert-arrive"))))
                .andExpect(content().string(not(containsString("title=\"서빙이"))));
    }

    @Test
    @DisplayName("HF77 GET /{slot} — 등급 사유: 맨 위 판 한 번, 교체와 되돌리기 비활성과 말풍선, 터치의 아래 글자 끔, 표 위 줄 없음")
    void detail_denied_bannerAndDisabled() throws Exception {
        String denied = "진단 자산의 교체와 되돌리기는 최고 관리자만 할 수 있습니다.";
        given(integrityService.loadGate(any(), any())).willReturn(new DiagnosticAssetGateResponse(denied, denied, true, null));
        mvc.perform(get("/system/diagnostic-asset/{slot}", "VMLINUZ"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesRegex("(?s).*<div class=\"n-alert n-alert-info n-alert-arrive\" role=\"status\">" + denied + "</div>.*")))
                .andExpect(content().string(matchesRegex("(?s).*data-tooltip=\"" + denied + "\" data-tooltip-touch=\"off\">\\s*<button[^>]*disabled[^>]*>교체</button>.*")))
                .andExpect(content().string(matchesRegex("(?s).*data-tooltip=\"" + denied + "\">\\s*<button[^>]*disabled[^>]*>되돌리기</button>.*")))
                .andExpect(content().string(not(containsString("class=\"n-hint\">서빙이"))));
    }

    @Test
    @DisplayName("HF77 GET /{slot} — 막는 사유가 없으면 교체와 되돌리기가 열려 있다")
    void detail_open() throws Exception {
        mvc.perform(get("/system/diagnostic-asset/{slot}", "VMLINUZ"))
                .andExpect(content().string(not(matchesRegex("(?s).*<button[^>]*disabled[^>]*>(교체|되돌리기)</button>.*"))))
                .andExpect(content().string(not(containsString("n-alert-arrive"))));
    }

    @Test
    @DisplayName("GET /{slot} — 비교체 슬롯(apkovl) 상세 200 (읽기전용, 버전 빈 목록)")
    void detail_nonReplaceable_ok() throws Exception {
        mvc.perform(get("/system/diagnostic-asset/{slot}", "APKOVL"))
                .andExpect(status().isOk())
                .andExpect(view().name("system/diagnostic-asset/detail"))
                .andExpect(model().attributeExists("slot", "versions", "gate"));
    }

    @Test
    @DisplayName("GET /{slot} — 없는 슬롯 이름(forging) → 404")
    void detail_unknownSlot_notFound() throws Exception {
        mvc.perform(get("/system/diagnostic-asset/{slot}", "bogus"))
                .andExpect(status().isNotFound());
    }
}
