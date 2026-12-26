package com.example.serverprovision.execution.asset.controller;

import com.example.serverprovision.execution.asset.dto.SealResult;
import com.example.serverprovision.execution.asset.dto.response.SystemAssetAreaGroupResponse;
import com.example.serverprovision.execution.asset.dto.response.SystemAssetOverviewResponse;
import com.example.serverprovision.execution.asset.dto.response.SystemAssetSlotResponse;
import com.example.serverprovision.execution.asset.exception.SystemAssetAreaNotFoundException;
import com.example.serverprovision.execution.asset.exception.SystemAssetSealNotSupportedException;
import com.example.serverprovision.execution.asset.exception.SystemAssetServingDisabledException;
import com.example.serverprovision.execution.asset.service.SystemAssetDashboardService;
import com.example.serverprovision.execution.asset.spi.SystemAssetAreaKey;
import com.example.serverprovision.global.history.AssetHistorySettingsService;
import com.example.serverprovision.global.history.dto.response.AssetHistorySettingsResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * E1-I-3-a CP4 — 통합 시스템 자산 컨트롤러의 HTTP 계층 검증. 대시보드·운영 설정·영역 봉인·재검증을 실제
 * 상태코드·리다이렉트·flash·model 로 확인한다(구 진단 대시보드/설정 테스트를 새 URL 로 이관, 단언 동형 유지).
 * 봉인만 영역 인자를 받아 다중화하며, 없는 영역(404)·미지원/미구성(409)·마커 IO 실패(500)의 advice 매핑은
 * Service mock 이 던지는 예외를 컨트롤러 try/catch 없이 실제로 흘려 검증한다(Mockito 대체는 서비스 단까지).
 */
@WebMvcTest(controllers = SystemAssetController.class)
@WithMockUser(roles = "SUPER_ADMIN")   // 봉인은 최고 관리자만 한다(경로 가드). 등급 거절은 SystemAssetGuardFlowTest
class SystemAssetControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SystemAssetDashboardService dashboardService;
    @MockitoBean
    AssetHistorySettingsService settingsService;
    @MockitoBean
    com.example.serverprovision.execution.asset.service.SealedFileInspector sealedFileInspector;
    @MockitoBean
    JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @BeforeEach
    void stubRenderContext() {
        given(dashboardService.loadOverview(any())).willReturn(overview());
        given(settingsService.getRetentionCount()).willReturn(3);
        given(settingsService.current()).willReturn(new AssetHistorySettingsResponse(3, null));
    }

    // ── 조회 화면 (성공) ─────────────────────────────────────────────────────

    @Test
    @DisplayName("GET /system/asset — 200 + overview 모델(영역 2개·집계값 렌더)")
    void dashboard_ok() throws Exception {
        mvc.perform(get("/system/asset"))
                .andExpect(status().isOk())
                .andExpect(view().name("system/asset/dashboard"))
                .andExpect(model().attributeExists("overview"))
                .andExpect(content().string(allOf(
                        containsString("진단 리눅스 부팅 자산"),
                        containsString("TFTP 부팅 인프라 자산"),
                        containsString("전체 정상 2 / 2"))));
    }

    @Test
    @DisplayName("GET /system/asset/settings — 200 + 보존폼·현재값·봉인맥락 모델")
    void settings_get_ok() throws Exception {
        mvc.perform(get("/system/asset/settings"))
                .andExpect(status().isOk())
                .andExpect(view().name("system/asset/settings"))
                .andExpect(model().attributeExists("retentionForm", "retentionSettings", "overview"));
    }

    // ── 액션 PRG (성공) ──────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /system/asset/settings — 유효 보존 개수 → 302 self-PRG + update 호출")
    void updateSettings_valid_redirects() throws Exception {
        mvc.perform(post("/system/asset/settings").param("retentionCount", "5"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/system/asset/settings"));
        verify(settingsService).update(5);
    }

    @Test
    @DisplayName("POST /system/asset/DIAGNOSTIC/seal — 302 대시보드 PRG + flash + seal 호출")
    void seal_diagnostic_redirects() throws Exception {
        given(dashboardService.seal("DIAGNOSTIC")).willReturn(new SealResult(6, 0, List.of()));

        mvc.perform(post("/system/asset/DIAGNOSTIC/seal"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/system/asset"))
                .andExpect(flash().attributeExists("flashMessage"));
        verify(dashboardService).seal("DIAGNOSTIC");
    }

    @Test
    @DisplayName("POST /system/asset/TFTP/seal — 302 대시보드 PRG + flash + seal 호출(다중 영역)")
    void seal_tftp_redirects() throws Exception {
        given(dashboardService.seal("TFTP")).willReturn(new SealResult(1, 0, List.of()));

        mvc.perform(post("/system/asset/TFTP/seal"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/system/asset"))
                .andExpect(flash().attributeExists("flashMessage"));
        verify(dashboardService).seal("TFTP");
    }

    @Test
    @DisplayName("POST /system/asset/recheck — 302 대시보드 PRG + 해시 캐시 무효화(강제 신선 재검증)")
    void recheck_redirects() throws Exception {
        mvc.perform(post("/system/asset/recheck"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/system/asset"))
                .andExpect(flash().attributeExists("flashMessage"));
        verify(sealedFileInspector).invalidateHashCache();
    }

    // ── HF9 : XHR(가로채기 fetch) 로 온 PRG 는 200 + X-Redirect-Location · flash 는 그대로 저장 ──────

    @Test
    @DisplayName("POST /system/asset/recheck (XHR) — 200 + X-Redirect-Location:/system/asset · flash 저장 · Location 없음")
    void recheck_xhr_returnsRedirectHeader() throws Exception {
        mvc.perform(post("/system/asset/recheck").header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andExpect(header().string(com.example.serverprovision.global.web.XhrRedirectFilter.REDIRECT_HEADER, "/system/asset"))
                .andExpect(header().doesNotExist("Location"))
                .andExpect(flash().attributeExists("flashMessage"));
        verify(sealedFileInspector).invalidateHashCache();
    }

    @Test
    @DisplayName("POST /system/asset/TFTP/seal (XHR) — 200 + X-Redirect-Location · flash 저장 · seal 호출")
    void seal_xhr_returnsRedirectHeader() throws Exception {
        given(dashboardService.seal("TFTP")).willReturn(new SealResult(1, 0, List.of()));

        mvc.perform(post("/system/asset/TFTP/seal").header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isOk())
                .andExpect(header().string(com.example.serverprovision.global.web.XhrRedirectFilter.REDIRECT_HEADER, "/system/asset"))
                .andExpect(flash().attributeExists("flashMessage"));
        verify(dashboardService).seal("TFTP");
    }

    // ── 400 : 보존 개수 필드 검증(SSR 폼은 재렌더 + 필드 에러) ──────────────────

    @Test
    @DisplayName("POST /system/asset/settings — 보존 개수 0 → 재렌더 + 필드 에러(update 미호출)")
    void updateSettings_zero_fieldError() throws Exception {
        mvc.perform(post("/system/asset/settings").param("retentionCount", "0"))
                .andExpect(status().isOk())
                .andExpect(view().name("system/asset/settings"))
                .andExpect(model().attributeHasFieldErrors("retentionForm", "retentionCount"));
        verify(settingsService, never()).update(anyInt());
    }

    @Test
    @DisplayName("POST /system/asset/settings — 숫자 아닌 값 → 재렌더 + 필드 에러(타입 불일치)")
    void updateSettings_nonNumeric_fieldError() throws Exception {
        mvc.perform(post("/system/asset/settings").param("retentionCount", "abc"))
                .andExpect(status().isOk())
                .andExpect(view().name("system/asset/settings"))
                .andExpect(model().attributeHasFieldErrors("retentionForm", "retentionCount"));
        verify(settingsService, never()).update(anyInt());
    }

    // ── 404 : 영역 키 위조 ────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /system/asset/NOPE/seal — 없는 영역 키 → 404 (SystemAssetAreaNotFound)")
    void seal_unknownArea_notFound() throws Exception {
        willThrow(SystemAssetAreaNotFoundException.of("NOPE")).given(dashboardService).seal("NOPE");

        mvc.perform(post("/system/asset/NOPE/seal"))
                .andExpect(status().isNotFound());
    }

    // ── 409 : 미구성(재사용) · 미지원(신규) ────────────────────────────────────

    @Test
    @DisplayName("POST /system/asset/DIAGNOSTIC/seal — 서빙 비활성 → 409 (ServingDisabled, direct POST 안전망)")
    void seal_servingDisabled_conflict() throws Exception {
        willThrow(SystemAssetServingDisabledException.servingDisabled()).given(dashboardService).seal("DIAGNOSTIC");

        mvc.perform(post("/system/asset/DIAGNOSTIC/seal"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST /system/asset/{area}/seal — 서비스가 봉인 미지원을 신고 → 409 (SealNotSupported advice 매핑)")
    void seal_notSupported_conflict() throws Exception {
        // 여기서는 서비스 mock 이 던지는 SealNotSupported 를 컨트롤러가 409 로 흘리는 advice 매핑만 검증한다.
        // 현재 프로덕션 영역(DIAGNOSTIC·TFTP)은 둘 다 봉인을 지원하므로, "봉인 미지원 영역의 default seal()
        // 이 실제로 이 예외를 던지는가"라는 domain trigger 는 SystemAssetAreaDefaultsTest 가 확장점 단에서 검증한다.
        willThrow(SystemAssetSealNotSupportedException.of(SystemAssetAreaKey.DIAGNOSTIC)).given(dashboardService).seal("DIAGNOSTIC");

        mvc.perform(post("/system/asset/DIAGNOSTIC/seal"))
                .andExpect(status().isConflict());
    }

    // ── 봉인의 일부 실패와 전부 실패 : 화면 이동으로 답하고 알림의 색과 문장으로 알린다(HF77) ──────────

    @Test
    @DisplayName("POST /system/asset/DIAGNOSTIC/seal — 일부 실패 → 302 + 경고 알림(기록, 실패 건수와 파일 이름, 생략). 성공 알림은 없다")
    void seal_partialFailure_warns() throws Exception {
        given(dashboardService.seal("DIAGNOSTIC")).willReturn(new SealResult(3, 1, List.of("vmlinuz-lts", "modloop-lts")));

        mvc.perform(post("/system/asset/DIAGNOSTIC/seal"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/system/asset"))
                .andExpect(flash().attribute("flashWarning",
                        "봉인하지 못한 파일이 있습니다. 기록 3건, 실패 2건(vmlinuz-lts, modloop-lts), 생략 1건(자산 미배치)."))
                .andExpect(flash().attributeCount(1));
    }

    @Test
    @DisplayName("POST /system/asset/TFTP/seal — 하나도 봉인하지 못함 → 302 + 오류 알림")
    void seal_allFailed_errors() throws Exception {
        given(dashboardService.seal("TFTP")).willReturn(new SealResult(0, 0, List.of("ipxe.efi")));

        mvc.perform(post("/system/asset/TFTP/seal"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("flashError", "봉인하지 못한 파일이 있습니다. 기록 0건, 실패 1건(ipxe.efi)."))
                .andExpect(flash().attributeCount(1));
    }

    @Test
    @DisplayName("POST /system/asset/DIAGNOSTIC/seal — 실패 0건이면 종전의 성공 알림(생략이 있으면 덧붙임)")
    void seal_success_message() throws Exception {
        given(dashboardService.seal("DIAGNOSTIC")).willReturn(new SealResult(5, 1, List.of()));

        mvc.perform(post("/system/asset/DIAGNOSTIC/seal"))
                .andExpect(flash().attribute("flashMessage", "무결성을 봉인했습니다. 기록 5건, 생략 1건(자산 미배치)."));
    }

    @Test
    @DisplayName("GET /system/asset — 경고와 오류 알림을 제 색의 판으로 그린다")
    void dashboard_rendersWarningAndErrorFlash() throws Exception {
        mvc.perform(get("/system/asset").flashAttr("flashWarning", "경고 문장"))
                .andExpect(content().string(org.hamcrest.Matchers.matchesRegex("(?s).*<div class=\"n-alert n-alert-warning n-lead\">경고 문장</div>.*")));
        mvc.perform(get("/system/asset").flashAttr("flashError", "오류 문장"))
                .andExpect(content().string(org.hamcrest.Matchers.matchesRegex("(?s).*<div class=\"n-alert n-alert-danger n-lead\">오류 문장</div>.*")));
    }

    // ── 봉인 버튼의 비활성 사유 : 서버가 정해 준 값을 그대로 그린다(HF77) ──────────────────────────

    @Test
    @DisplayName("GET /system/asset — 최고 관리자이고 서빙 활성이면 맨 위 판이 없고 봉인 버튼이 열려 있다")
    void dashboard_sealOpen() throws Exception {
        mvc.perform(get("/system/asset"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("n-alert-arrive"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.matchesRegex("(?s).*<button[^>]*disabled[^>]*>봉인</button>.*"))));
    }

    @Test
    @DisplayName("GET /system/asset, /settings — 등급 사유가 있으면 맨 위 판 한 번 + 봉인 버튼 비활성과 말풍선, 터치의 아래 글자는 끈다")
    void sealDenied_bannerAndDisabledButtons() throws Exception {
        String denied = "무결성 봉인은 최고 관리자만 할 수 있습니다.";
        SystemAssetAreaGroupResponse area = new SystemAssetAreaGroupResponse("DIAGNOSTIC", "진단 리눅스 부팅 자산", "CONFIGURED",
                List.of(row("VMLINUZ", "커널 (vmlinuz-lts)", "vmlinuz-lts")), 1, 1, true, List.of(), denied, null);
        given(dashboardService.loadOverview(any())).willReturn(new SystemAssetOverviewResponse(List.of(area), 1, 1, denied));

        for (String url : new String[]{"/system/asset", "/system/asset/settings"}) {
            mvc.perform(get(url))
                    .andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.matchesRegex(
                            "(?s).*<div class=\"n-alert n-alert-info n-alert-arrive[^\"]*\" role=\"status\">" + denied + "</div>.*")))
                    .andExpect(content().string(org.hamcrest.Matchers.matchesRegex(
                            "(?s).*data-tooltip=\"" + denied + "\" data-tooltip-touch=\"off\">\\s*<button[^>]*disabled[^>]*>봉인</button>.*")));
        }
    }

    @Test
    @DisplayName("GET /system/asset — 서빙 비활성 사유는 종전대로 버튼의 말풍선만(맨 위 판 없음, 터치의 아래 글자는 켜 둔다)")
    void sealServingOff_tooltipOnly() throws Exception {
        String servingOff = "서빙이 비활성이라 봉인할 수 없습니다.";
        SystemAssetAreaGroupResponse area = new SystemAssetAreaGroupResponse("TFTP", "TFTP 부팅 인프라 자산", "NOT_CONFIGURED",
                List.of(row("IPXE_EFI", "iPXE 부트 (ipxe.efi)", "ipxe.efi")), 0, 1, true, List.of(), servingOff, null);
        given(dashboardService.loadOverview(any())).willReturn(new SystemAssetOverviewResponse(List.of(area), 0, 1, null));

        mvc.perform(get("/system/asset"))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("n-alert-arrive"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("data-tooltip-touch"))))
                .andExpect(content().string(org.hamcrest.Matchers.matchesRegex(
                        "(?s).*data-tooltip=\"" + servingOff + "\">\\s*<button[^>]*disabled[^>]*>봉인</button>.*")));
    }

    // ── 픽스처 ──────────────────────────────────────────────────────────────

    /** 봉인 지원·서빙 활성인 영역 2개(진단·TFTP), 각 정상 슬롯 1행. 대시보드·설정 화면 렌더에 충분하다. */
    private static SystemAssetOverviewResponse overview() {
        SystemAssetAreaGroupResponse diagnostic = new SystemAssetAreaGroupResponse(
                "DIAGNOSTIC", "진단 리눅스 부팅 자산", "CONFIGURED",
                List.of(row("VMLINUZ", "커널 (vmlinuz-lts)", "vmlinuz-lts")), 1, 1, true, List.of(), null, null);
        SystemAssetAreaGroupResponse tftp = new SystemAssetAreaGroupResponse(
                "TFTP", "TFTP 부팅 인프라 자산", "CONFIGURED",
                List.of(row("IPXE_EFI", "iPXE 부트 (ipxe.efi)", "ipxe.efi")), 1, 1, true, List.of(), null, null);
        return new SystemAssetOverviewResponse(List.of(diagnostic, tftp), 2, 2, null);
    }

    private static SystemAssetSlotResponse row(String key, String label, String filename) {
        return new SystemAssetSlotResponse(
                key, label, "netboot 아티팩트", filename, "단일 파일",
                true, false, "13.0 MB", null, "원본 유지", "n-badge-green", "패키지 업데이트 시");
    }

    // ── E4-1-a-4 — Windows 설치 소스 영역의 [드라이버 페이로드 조립] 버튼 ──────────────────────

    private static SystemAssetAreaGroupResponse windowsArea(String actionBlockReason) {
        return new SystemAssetAreaGroupResponse("WINDOWS_INSTALL", "Windows 설치 소스 (Samba 공유)", "CONFIGURED",
                List.of(row("BOOT_WIM", "WinPE 부팅 이미지 (boot.wim)", "sources/boot.wim")), 1, 1, false,
                List.of(new com.example.serverprovision.execution.asset.dto.response.AssetContextItemResponse(
                        "드라이버 페이로드", "미조립 · 제외 1", "n-badge-orange")), null, actionBlockReason);
    }

    @Test
    @DisplayName("GET /system/asset — Windows 영역만 조립 버튼(전용 경로) · 차단 사유 없으면 활성 · chip '드라이버 페이로드' 렌더 · 봉인 버튼 없음")
    void dashboard_windowsArea_assembleButton() throws Exception {
        given(dashboardService.loadOverview(any())).willReturn(new SystemAssetOverviewResponse(List.of(windowsArea(null)), 1, 1, null));

        mvc.perform(get("/system/asset"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/system/windows-install/oem-sync")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("드라이버 페이로드 조립")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("드라이버 페이로드 미조립 · 제외 1")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("/system/asset/WINDOWS_INSTALL/seal"))));
    }

    @Test
    @DisplayName("GET /system/asset — 차단 사유가 있으면 조립 버튼 disabled + 사유 tooltip(서버 409 가드와 같은 판정)")
    void dashboard_windowsArea_assembleBlocked() throws Exception {
        given(dashboardService.loadOverview(any())).willReturn(new SystemAssetOverviewResponse(
                List.of(windowsArea("sources/$OEM$ 에 쓰기 권한이 없습니다.")), 1, 1, null));

        mvc.perform(get("/system/asset"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("sources/$OEM$ 에 쓰기 권한이 없습니다.")))
                .andExpect(content().string(org.hamcrest.Matchers.matchesRegex("(?s).*<button[^>]*disabled[^>]*>드라이버 페이로드 조립</button>.*")));
    }
}
