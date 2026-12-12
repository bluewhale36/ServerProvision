package com.example.serverprovision.provisioning.biossetting.controller;

import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateStaleException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.provisioning.biossetting.dto.request.BiosSettingTemplateUpdateRequest;
import com.example.serverprovision.provisioning.biossetting.dto.request.BiosTemplateCompatibilityRequest;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateSummaryResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse.Difference;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse.Mismatch;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse.Row;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse.Badge;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosTemplateFirmwareRejectedException;
import com.example.serverprovision.provisioning.biossetting.service.BiosSettingTemplateCommandService;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateCompatibilityQueryService;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.exception.InvalidBiosValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 호환 펌웨어의 흐름. 수정 요청이 값과 호환 목록을 함께 싣는 것, 판정 미리 보기, 펌웨어 때문에 거절되는 경우를 본다.
 * 서비스는 대역으로 세우고 요청 검증과 예외의 HTTP 매핑은 실제로 돈다.
 */
@WebMvcTest(controllers = BiosSettingTemplateRestController.class)
class BiosSettingTemplateRestControllerCompatibilityFlowTest {

    private static final String MISMATCH_REASON =
            "호환 펌웨어(F31)와 맞지 않는 값이 있습니다. 값을 되돌리거나 그 펌웨어를 호환에서 제거해야 합니다.";

    @Autowired MockMvc mvc;

    @MockitoBean BiosSettingTemplateCommandService commandService;
    @MockitoBean BiosTemplateCompatibilityQueryService compatibilityQueryService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static final String UPDATE_BODY = """
            {"name": "Rocky9 표준 v2", "description": "개정",
             "attributes": {"BootMode": "Legacy"}, "version": 0, "compatibleBiosIds": [31, 33]}
            """;

    private static final String PREVIEW_BODY = """
            {"attributes": {"BootMode": "Legacy"}, "version": 0, "compatibleBiosIds": [31]}
            """;

    /* ─────────────────────────── 수정: 값과 호환 목록을 함께 ─────────────────────────── */

    @Test
    @DisplayName("PUT /{id}: 값과 호환 펌웨어 목록이 한 요청으로 서비스에 닿는다")
    void update_carriesCompatibleIds() throws Exception {
        given(commandService.update(eq(1L), any())).willReturn(new BiosSettingTemplateSummaryResponse(
                1L, "Rocky9 표준 v2", "개정", 6L, "MS73-HB1", new BiosTemplateFirmwareResponse(32L, "F32", List.of()),
                1, false, LocalDateTime.now()));

        mvc.perform(put("/provisioning/bios-setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baseFirmware.version").value("F32"));

        ArgumentCaptor<BiosSettingTemplateUpdateRequest> captor = ArgumentCaptor.forClass(BiosSettingTemplateUpdateRequest.class);
        verify(commandService).update(eq(1L), captor.capture());
        assertThat(captor.getValue().compatibleBiosIds()).containsExactly(31L, 33L);
        assertThat(captor.getValue().attributes()).containsEntry("BootMode", "Legacy");
    }

    @Test
    @DisplayName("PUT /{id}: 호환 목록을 빼고 보내면 400 + fieldErrors[compatibleBiosIds]")
    void update_missingCompatibleIds_returns400() throws Exception {
        mvc.perform(put("/provisioning/bios-setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Rocky9 표준 v2\", \"attributes\": {\"BootMode\": \"Legacy\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'compatibleBiosIds')]").exists());
    }

    @Test
    @DisplayName("PUT /{id}: 값이 호환 펌웨어와 어긋나면 409 이고 본문이 [저장] 의 비활성 사유와 같은 문장이다")
    void update_mismatchWithCompatible_returns409() throws Exception {
        given(commandService.update(eq(1L), any()))
                .willThrow(BiosTemplateFirmwareRejectedException.mismatched(MISMATCH_REASON));

        mvc.perform(put("/provisioning/bios-setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(MISMATCH_REASON));
    }

    @Test
    @DisplayName("PUT /{id}: 승인되지 않은 펌웨어를 호환으로 더하면 409")
    void update_addsIneligibleFirmware_returns409() throws Exception {
        given(commandService.update(eq(1L), any()))
                .willThrow(BiosTemplateFirmwareRejectedException.ineligible("F29", BiosTemplateFirmwareBlock.NOT_APPROVED));

        mvc.perform(put("/provisioning/bios-setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("BIOS 펌웨어 F29: 승인되지 않은 펌웨어는 고를 수 없습니다."));
    }

    @Test
    @DisplayName("PUT /{id}: 기준 펌웨어를 호환으로 보내면 409")
    void update_baseAsCompatible_returns409() throws Exception {
        given(commandService.update(eq(1L), any())).willThrow(BiosTemplateFirmwareRejectedException.baseAsCompatible());

        mvc.perform(put("/provisioning/bios-setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("기준 펌웨어는 호환 펌웨어로 추가할 수 없습니다."));
    }

    @Test
    @DisplayName("PUT /{id}: 다른 메인보드의 펌웨어를 호환으로 보내면 404, 기준 펌웨어를 쓸 수 없게 된 템플릿도 404")
    void update_forgedFirmwareAndUnusableBase_return404() throws Exception {
        given(commandService.update(eq(1L), any())).willThrow(new BiosNotFoundException(6L, 777L));
        given(commandService.update(eq(2L), any()))
                .willThrow(BiosCatalogNotFoundException.baseUnusable(BiosTemplateFirmwareBlock.NOT_APPROVED));

        mvc.perform(put("/provisioning/bios-setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isNotFound());
        mvc.perform(put("/provisioning/bios-setting/{id}", 2L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(BiosTemplateFirmwareBlock.NOT_APPROVED.baseMessage()));
    }

    /* ─────────────────────────── 판정 미리 보기 ─────────────────────────── */

    private static BiosTemplateCompatibilityResponse preview() {
        return new BiosTemplateCompatibilityResponse(List.of(
                new Row(new BiosTemplateFirmwareResponse(31L, "F31", List.of(new Badge("최신", "n-badge-blue"))),
                        true, true,
                        List.of(new Mismatch("BootMode", "Boot Mode", "Legacy(허용 값: UEFI)")),
                        List.of(new Difference("기본값 차이", "QuietBoot", "Quiet Boot", "Enabled", "Disabled"),
                                new Difference("이 펌웨어에만 있는 항목", "PatrolScrub", "Patrol Scrub", null, null)),
                        true, null),
                new Row(new BiosTemplateFirmwareResponse(29L, "F29", List.of(new Badge("미검증", "n-badge-gray"))),
                        false, false, List.of(), List.of(), false, "승인되지 않은 펌웨어는 고를 수 없습니다.")),
                List.of(MISMATCH_REASON));
    }

    @Test
    @DisplayName("POST /{id}/compatibility: 200. 펌웨어마다 표지, 불일치, 차이, 추가할 수 없는 사유가 실리고 저장 차단 사유가 함께 온다")
    void compatibility_returnsRowsAndSaveBlocks() throws Exception {
        given(compatibilityQueryService.preview(eq(1L), any())).willReturn(preview());

        mvc.perform(post("/provisioning/bios-setting/{id}/compatibility", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(PREVIEW_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firmwares.length()").value(2))
                .andExpect(jsonPath("$.firmwares[0].firmware.version").value("F31"))
                .andExpect(jsonPath("$.firmwares[0].firmware.badges[0].label").value("최신"))
                .andExpect(jsonPath("$.firmwares[0].firmware.badges[0].cssClass").value("n-badge-blue"))
                .andExpect(jsonPath("$.firmwares[0].listed").value(true))
                .andExpect(jsonPath("$.firmwares[0].judged").value(true))
                .andExpect(jsonPath("$.firmwares[0].mismatches[0].displayName").value("Boot Mode"))
                .andExpect(jsonPath("$.firmwares[0].mismatches[0].attributeName").value("BootMode"))
                .andExpect(jsonPath("$.firmwares[0].mismatches[0].detail").value("Legacy(허용 값: UEFI)"))
                .andExpect(jsonPath("$.firmwares[0].differences[0].kindLabel").value("기본값 차이"))
                .andExpect(jsonPath("$.firmwares[0].differences[0].baseValue").value("Enabled"))
                .andExpect(jsonPath("$.firmwares[0].differences[1].baseValue").doesNotExist())
                .andExpect(jsonPath("$.firmwares[0].firmwareOnlyItems").value(true))
                .andExpect(jsonPath("$.firmwares[1].judged").value(false))
                .andExpect(jsonPath("$.firmwares[1].addBlockReason").value("승인되지 않은 펌웨어는 고를 수 없습니다."))
                .andExpect(jsonPath("$.saveBlockReasons[0]").value(MISMATCH_REASON));

        ArgumentCaptor<BiosTemplateCompatibilityRequest> captor = ArgumentCaptor.forClass(BiosTemplateCompatibilityRequest.class);
        verify(compatibilityQueryService).preview(eq(1L), captor.capture());
        assertThat(captor.getValue().compatibleBiosIds()).containsExactly(31L);
        assertThat(captor.getValue().attributes()).containsEntry("BootMode", "Legacy");
    }

    @Test
    @DisplayName("POST /{id}/compatibility: 값을 하나도 고르지 않은 요청도 받는다")
    void compatibility_acceptsEmptyAttributes() throws Exception {
        given(compatibilityQueryService.preview(eq(1L), any()))
                .willReturn(new BiosTemplateCompatibilityResponse(List.of(), List.of()));

        mvc.perform(post("/provisioning/bios-setting/{id}/compatibility", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{\"attributes\": {}, \"version\": 0, \"compatibleBiosIds\": []}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firmwares.length()").value(0))
                .andExpect(jsonPath("$.saveBlockReasons.length()").value(0));
    }

    @Test
    @DisplayName("POST /{id}/compatibility: 호환 목록이나 속성 변경분을 빼면 400")
    void compatibility_missingFields_return400() throws Exception {
        mvc.perform(post("/provisioning/bios-setting/{id}/compatibility", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{\"attributes\": {}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'compatibleBiosIds')]").exists());
        mvc.perform(post("/provisioning/bios-setting/{id}/compatibility", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{\"version\": 0, \"compatibleBiosIds\": []}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'attributes')]").exists());
    }

    @Test
    @DisplayName("POST /{id}/compatibility: 기준 펌웨어의 허용 값이 아닌 값은 저장과 같은 400 이다")
    void compatibility_invalidValue_returns400() throws Exception {
        given(compatibilityQueryService.preview(eq(1L), any())).willThrow(
                new InvalidBiosValueException(BiosAttributeName.of("BootMode"), "허용되지 않은 값입니다: 'Legacy2'"));

        mvc.perform(post("/provisioning/bios-setting/{id}/compatibility", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(PREVIEW_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'BootMode')]").exists());
    }

    @Test
    @DisplayName("POST /{id}/compatibility: 없는 템플릿과 기준 펌웨어를 쓸 수 없게 된 템플릿은 404")
    void compatibility_notFound() throws Exception {
        willThrow(new BiosSettingTemplateNotFoundException(99L)).given(compatibilityQueryService).preview(eq(99L), any());
        willThrow(BiosCatalogNotFoundException.baseUnusable(BiosTemplateFirmwareBlock.IN_TRASH))
                .given(compatibilityQueryService).preview(eq(2L), any());

        mvc.perform(post("/provisioning/bios-setting/{id}/compatibility", 99L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(PREVIEW_BODY))
                .andExpect(status().isNotFound());
        mvc.perform(post("/provisioning/bios-setting/{id}/compatibility", 2L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(PREVIEW_BODY))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("PUT /{id}: 화면을 연 뒤 템플릿이 바뀌었으면 409 이고 본문이 화면을 다시 열라고 말한다")
    void update_staleVersion_returns409() throws Exception {
        given(commandService.update(eq(1L), any())).willThrow(new BiosSettingTemplateStaleException());

        mvc.perform(put("/provisioning/bios-setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이 템플릿이 그 사이 바뀌었습니다. 화면을 다시 열어야 합니다."));
    }

    @Test
    @DisplayName("PUT /{id}: 버전을 빼고 보내면 400 + fieldErrors[version]. 서비스에 닿지 않는다")
    void update_withoutVersion_returns400() throws Exception {
        mvc.perform(put("/provisioning/bios-setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"표준\", \"attributes\": {\"BootMode\": \"Legacy\"}, \"compatibleBiosIds\": []}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'version')].message").value("화면을 다시 열어야 합니다."));
        verify(commandService, org.mockito.Mockito.never()).update(any(), any());
    }

    @Test
    @DisplayName("PUT /{id}: 요청의 버전이 서비스에 그대로 닿는다")
    void update_passesVersion() throws Exception {
        mvc.perform(put("/provisioning/bios-setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"표준\", \"attributes\": {\"BootMode\": \"Legacy\"}, \"compatibleBiosIds\": [], \"version\": 7}"))
                .andExpect(status().isOk());
        ArgumentCaptor<BiosSettingTemplateUpdateRequest> request = ArgumentCaptor.forClass(BiosSettingTemplateUpdateRequest.class);
        verify(commandService).update(eq(1L), request.capture());
        assertThat(request.getValue().version()).isEqualTo(7L);
    }
}
