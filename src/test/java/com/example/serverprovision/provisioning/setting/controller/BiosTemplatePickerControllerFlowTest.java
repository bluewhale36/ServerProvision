package com.example.serverprovision.provisioning.setting.controller;

import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse;
import com.example.serverprovision.provisioning.setting.dto.request.BiosTemplatePickerRequest;
import com.example.serverprovision.provisioning.setting.dto.response.BiosTemplatePickerResponse;
import com.example.serverprovision.provisioning.setting.enums.BiosTemplateTargetRelation;
import com.example.serverprovision.provisioning.setting.service.BiosTemplatePickerService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * U12: 정의서 폼의 BIOS 세팅 템플릿 조회 창 조각(HTTP 계층). 서비스는 mock 이고 조각은 실제로 렌더된다.
 * 지정 버전을 선언하지 않은 줄은 고를 수 없는 표지 없이 흐리게 그려지고, 사유와 '불일치' 배지가 붙는다.
 */
@WebMvcTest(controllers = {BiosTemplatePickerController.class})
class BiosTemplatePickerControllerFlowTest {

    @Autowired MockMvc mvc;
    @MockitoBean BiosTemplatePickerService pickerService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static BiosTemplateFirmwareResponse fw(long id, String version, String... badges) {
        return new BiosTemplateFirmwareResponse(id, version,
                java.util.Arrays.stream(badges).map(label -> new BiosTemplateFirmwareResponse.Badge(label, "n-badge-blue")).toList());
    }

    private static BiosTemplatePickerResponse.Row row(long id, String name, BiosTemplateTargetRelation relation, String reason,
                                                      List<BiosTemplateFirmwareResponse> compatible) {
        return new BiosTemplatePickerResponse.Row(id, name, 6L, "MS74-HB0", fw(33L, "F33", "최신"), compatible,
                List.of(33L, 32L), relation, reason);
    }

    @Test
    @DisplayName("GET(2xx) 지정 버전: 선언한 줄은 고를 수 있고, 선언하지 않은 줄은 흐림 + 사유 + '불일치'. 호환 펌웨어는 한 줄에 하나")
    void pinned_rendersBlockedRowWithReason() throws Exception {
        String reason = "지정한 BIOS 펌웨어(F32)를 기준이나 호환으로 두지 않은 템플릿입니다.";
        given(pickerService.find(any())).willReturn(new BiosTemplatePickerResponse("F32",
                List.of(new BiosTemplatePickerResponse.BoardChip(6L, "MS74-HB0")),
                List.of(row(1L, "MS74 F32+F33", BiosTemplateTargetRelation.PINNED_DECLARED, null,
                                List.of(fw(32L, "F32"), fw(34L, "F34", "사용 중단"))),
                        row(2L, "MS74 F33 전용", BiosTemplateTargetRelation.PINNED_UNDECLARED, reason, List.of()))));

        String html = mvc.perform(get("/provisioning/setting/bios-template-picker")
                        .param("boardIds", "6").param("pinnedFirmwareId", "32"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("data-template-picker", "지정한 BIOS 펌웨어(F32)를 기준이나 호환으로 둔 템플릿만 고를 수 있습니다.",
                "<th class=\"center\">굽을 펌웨어</th>", reason, ">불일치<", ">호환<");
        assertThat(html).containsPattern("<tr\\s+data-picker-id=\"1\"\\s+data-picker-selectable=\"true\"\\s+data-server-selectable=\"true\"");
        // 막힌 줄에는 고를 수 있음 표지가 없다(picker-multi.js 가 세지도 옮기지도 않는다)
        assertThat(html).containsPattern("<tr data-picker-id=\"2\" data-board-model-id=\"6\"[^>]*class=\"n-lookup-row-disabled\">");
        assertThat(html).contains("data-firmware-ids=\"33,32\"");
        // 호환 펌웨어는 쉼표로 잇지 않고 템플릿 화면과 같은 조각으로 한 줄씩(디자인 판정)
        assertThat(html).containsPattern("<div>\\s*<code>F32</code>\\s*</div>\\s*<div>\\s*<code>F34</code>");
        assertThat(html).doesNotContain("F32, F34");

        ArgumentCaptor<BiosTemplatePickerRequest> query = ArgumentCaptor.forClass(BiosTemplatePickerRequest.class);
        verify(pickerService).find(query.capture());
        assertThat(query.getValue().boardIds()).containsExactly(6L);
        assertThat(query.getValue().pinned()).hasValue(32L);
    }

    @Test
    @DisplayName("GET(2xx) 검색: 이름 · 메인보드 칩이 조건으로 실리고 고른 칩은 체크된 채 다시 그려진다. 결과가 없으면 빈 줄")
    void search_bindsConditions() throws Exception {
        given(pickerService.find(any())).willReturn(new BiosTemplatePickerResponse(null,
                List.of(new BiosTemplatePickerResponse.BoardChip(6L, "MS74-HB0"), new BiosTemplatePickerResponse.BoardChip(7L, "MS73-HB1")),
                List.of()));

        String html = mvc.perform(get("/provisioning/setting/bios-template-picker")
                        .param("boardIds", "6", "7").param("q", "표준").param("boards", "7"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).containsPattern("name=\"boards\" value=\"7\" checked");
        assertThat(html).doesNotContainPattern("name=\"boards\" value=\"6\" checked");
        assertThat(html).contains("value=\"표준\"", "검색 결과가 없습니다.");
        ArgumentCaptor<BiosTemplatePickerRequest> query = ArgumentCaptor.forClass(BiosTemplatePickerRequest.class);
        verify(pickerService).find(query.capture());
        assertThat(query.getValue().boards()).isEqualTo(Set.of(7L));
        assertThat(query.getValue().pinned()).isEmpty();
    }

    @Test
    @DisplayName("GET(400) 메인보드 id 가 숫자가 아니면 거절한다")
    void malformedBoardId_returns400() throws Exception {
        mvc.perform(get("/provisioning/setting/bios-template-picker").param("boardIds", "abc"))
                .andExpect(status().isBadRequest());
    }
}
