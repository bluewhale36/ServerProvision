package com.example.serverprovision.management.os.controller;

import com.example.serverprovision.global.lifecycle.LifecycleStage;
import com.example.serverprovision.global.marker.IntegrityStatus;
import com.example.serverprovision.management.os.dto.response.ISOResponse;
import com.example.serverprovision.management.os.dto.response.OSMetadataResponse;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.management.os.exception.OSMetadataNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;

import java.io.FileInputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HF47: OS 목록의 조각 엔드포인트가 전체 화면 없이도 그려지는지(HTTP 계층). 서비스는 mock 이고 템플릿은 실제로 렌더된다.
 * 종전에는 ISO 구획 조각이 전체 화면 반복문의 group 을 읽어 조각만 그리면 렌더 예외가 났다.
 */
@WebMvcTest(controllers = {OSMetadataController.class})
class OSMetadataControllerFragmentFlowTest {

    private static final String ISO_ADD_LINK = "href=\"/management/os/3/iso/new\"";
    private static final String UNSUPPORTED_TIP = "지원하지 않는 OS 입니다.";

    @Autowired MockMvc mvc;
    @Autowired ThymeleafViewResolver thymeleafViewResolver;

    @MockitoBean com.example.serverprovision.management.os.service.iso.IsoLifecycleService isoLifecycleService;   // HF74
    @MockitoBean com.example.serverprovision.management.os.service.metadata.OSMetadataService osMetadataService;
    @MockitoBean com.example.serverprovision.management.os.service.metadata.OSMetadataLifecycleService osMetadataLifecycleService;
    @MockitoBean com.example.serverprovision.global.trash.service.TypedNameVerifier typedNameVerifier;
    @MockitoBean com.example.serverprovision.global.trash.service.UserPurgeService userPurgeService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static OSMetadataResponse os(OSName osName, List<ISOResponse> isos) {
        return new OSMetadataResponse(3L, osName, "9.7", "", true, false, false, LifecycleStage.of(false, false),
                isos, List.of(), List.of());
    }

    private static ISOResponse liveIso() {
        return new ISOResponse(10L, "Rocky 9.7", "/mnt/iso/rocky-9.7.iso", "", true, false, false,
                LifecycleStage.of(false, false), true, true, List.of(), 0, IntegrityStatus.NOT_VERIFIED,
                false, false, false, false, false, null);
    }

    @Test
    @DisplayName("GET iso-section-fragment(2xx) : 지원 OS 는 조각만으로 'ISO 추가' 링크를 그린다")
    void isoSection_supportedOs_rendersAddLink() throws Exception {
        given(osMetadataService.findById(3L, false)).willReturn(os(OSName.ROCKY_LINUX_9, List.of(liveIso())));

        mvc.perform(get("/management/os/3/iso-section-fragment"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("n-iso-section-wrap")))
                .andExpect(content().string(containsString("rocky-9.7.iso")))
                .andExpect(content().string(containsString(ISO_ADD_LINK)))
                .andExpect(content().string(not(containsString(UNSUPPORTED_TIP))));
    }

    @Test
    @DisplayName("GET iso-section-fragment(2xx) : 미지원 옛 OS 는 막힌 'ISO 추가' 버튼과 사유를 그린다")
    void isoSection_unsupportedOs_rendersBlockedButton() throws Exception {
        given(osMetadataService.findById(3L, false)).willReturn(os(OSName.ROCKY_LINUX, List.of()));

        mvc.perform(get("/management/os/3/iso-section-fragment"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(UNSUPPORTED_TIP)))
                .andExpect(content().string(not(containsString(ISO_ADD_LINK))));
    }

    @Test
    @DisplayName("GET iso-section-fragment(2xx) : 목록 조건을 받으면 삭제 포함으로 조회하고 폼 숨은 입력에 같은 값을 싣는다")
    void isoSection_forwardsListConditionsToHiddenInputs() throws Exception {
        given(osMetadataService.findById(3L, true)).willReturn(os(OSName.ROCKY_LINUX_9, List.of(liveIso())));

        mvc.perform(get("/management/os/3/iso-section-fragment")
                        .param("selectKey", "ROCKY_LINUX_9").param("includeDeleted", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"selectKey\" value=\"ROCKY_LINUX_9\"")))
                .andExpect(content().string(containsString("name=\"includeDeleted\" value=\"true\"")));
    }

    @Test
    @DisplayName("GET 목록과 iso-section-fragment(2xx) : 진행 중인 프로비저닝이 쓰는 ISO 와 그 OS 버전은 [삭제] 가 비활성이고 사유가 보인다(HF74)")
    void deleteBlockedWhileRunning() throws Exception {
        String isoReason = "이 ISO 를 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
        String osReason = "이 OS 버전의 ISO 를 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
        OSMetadataResponse os = os(OSName.ROCKY_LINUX_9, List.of(liveIso()));
        given(osMetadataService.findById(3L, false)).willReturn(os);
        given(osMetadataService.findAllGrouped(org.mockito.ArgumentMatchers.any())).willReturn(List.of(
                com.example.serverprovision.management.os.dto.response.OSGroupResponse.of(OSName.ROCKY_LINUX_9, List.of(os))));
        given(isoLifecycleService.softDeleteBlockReasons(List.of(10L))).willReturn(java.util.Map.of(10L, isoReason));
        given(osMetadataLifecycleService.softDeleteBlockReasons(List.of(3L))).willReturn(java.util.Map.of(3L, osReason));

        mvc.perform(get("/management/os/3/iso-section-fragment"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"" + isoReason + "\"")))
                .andExpect(content().string(not(containsString("action=\"/management/os/3/iso/10/delete\""))));
        mvc.perform(get("/management/os"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"" + isoReason + "\"")))
                .andExpect(content().string(containsString("data-tooltip=\"" + osReason + "\"")))
                .andExpect(content().string(not(containsString("action=\"/management/os/3/delete\""))));
    }

    @Test
    @DisplayName("GET iso-section-fragment(404) : 없는 OS 는 404")
    void isoSection_unknownOs_returns404() throws Exception {
        given(osMetadataService.findById(99L, false)).willThrow(new OSMetadataNotFoundException(99L));

        mvc.perform(get("/management/os/99/iso-section-fragment"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET env-groups-fragment(2xx) : 설치 환경 조각이 조각만으로 그려진다")
    void envGroups_rendersStandalone() throws Exception {
        given(osMetadataService.findById(3L)).willReturn(os(OSName.ROCKY_LINUX_9, List.of()));

        mvc.perform(get("/management/os/3/env-groups-fragment"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("n-env-groups-wrap")));
    }

    @Test
    @DisplayName("GET env-groups-fragment(404) : 없는 OS 는 404")
    void envGroups_unknownOs_returns404() throws Exception {
        given(osMetadataService.findById(99L)).willThrow(new OSMetadataNotFoundException(99L));

        mvc.perform(get("/management/os/99/env-groups-fragment"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("렌더 예외 : 버퍼보다 큰 출력 뒤 예외가 나도 응답이 200 으로 확정되지 않는다(Q1)")
    void renderFailure_doesNotCommitResponse() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setBufferSize(1024);
        var view = thymeleafViewResolver.resolveViewName("hf47/partial-output-probe", Locale.KOREA);

        assertThatThrownBy(() -> view.render(Map.of(), new MockHttpServletRequest(), response))
                .isInstanceOf(Exception.class);
        assertThat(response.isCommitted()).isFalse();
        assertThat(response.getContentAsString()).isEmpty();
    }

    @Test
    @DisplayName("설정 : main application.properties 가 템플릿을 다 그린 뒤 보내도록 둔다(테스트 설정이 main 을 가리므로 따로 확인)")
    void mainProperties_disablePartialOutput() throws Exception {
        Properties main = new Properties();
        try (var in = new FileInputStream("src/main/resources/application.properties")) {
            main.load(in);
        }
        assertThat(main.getProperty("spring.thymeleaf.servlet.produce-partial-output-while-processing"))
                .isEqualTo("false");
    }
}
