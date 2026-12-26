package com.example.serverprovision.provisioning.biossetting.controller;

import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingBoardCardResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateCreateViewResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateCreateViewResponse.CopyPrefill;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateCreateViewResponse.NotCarried;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse.CompatibleFirmware;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse.StaleEntry;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateEditViewResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateSummaryResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse.Badge;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareSelectResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareSelectResponse.CopySource;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareSelectResponse.Option;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.service.BiosSettingTemplateQueryService;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateAuthoringQueryService;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosAttributeControl;
import com.example.serverprovision.provisioning.domain.BiosDependency;
import com.example.serverprovision.provisioning.domain.BiosPage;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.enums.BiosComplexHint;
import com.example.serverprovision.provisioning.domain.enums.BiosDependencyCombinator;
import com.example.serverprovision.provisioning.domain.enums.BiosDependencyCondition;
import com.example.serverprovision.provisioning.domain.enums.RedfishMapToProperty;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosPageFlags;
import com.example.serverprovision.provisioning.domain.vo.PageId;
import com.example.serverprovision.provisioning.dto.response.BiosSetupPageResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;

import static com.example.serverprovision.support.BiosTemplateFixtures.enumAttr;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * BIOS 세팅 템플릿의 화면. 목록, 메인보드 선택, 기준 펌웨어 선택, 작성과 복제, 상세, 수정.
 * 서비스는 대역으로 세우고 실제 템플릿을 렌더해 화면에 무엇이 보이는지와 404 매핑을 본다.
 */
@WebMvcTest(controllers = BiosSettingTemplateController.class)
class BiosSettingTemplateControllerTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 30, 14, 0);
    private static final String NOT_APPROVED = "승인되지 않은 펌웨어는 고를 수 없습니다.";

    @Autowired MockMvc mvc;

    @MockitoBean BiosSettingTemplateQueryService queryService;
    @MockitoBean BiosTemplateAuthoringQueryService authoringQueryService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static BiosTemplateFirmwareResponse fw(long id, String version, Badge... badges) {
        return new BiosTemplateFirmwareResponse(id, version, List.of(badges));
    }

    private static final Badge LATEST = new Badge("최신", "n-badge-blue");
    private static final Badge UNVERIFIED = new Badge("미검증", "n-badge-gray");
    private static final Badge DISABLED = new Badge("비활성", "n-badge-off");

    private static BiosSetupPageResponse emptyMenu() {
        return new BiosSetupPageResponse("MS74-HB0", List.of(), List.of(), List.of());
    }

    /** 화면 둘. 첫 화면에는 조절 설정과 조건부 대상이 놓이고 설정 하나가 덧붙는다. 둘째 화면은 비어 있다. */
    private static BiosSetupPageResponse menuWithAppended() {
        BiosAttribute controller = enumAttr("EagleStream0088", "Power Performance Tuning", "OS Controls EPB",
                "OS Controls EPB", "BIOS Controls EPB");
        BiosAttribute target = enumAttr("EagleStream0089", "ENERGY_PERF_BIAS_CFG mode", "Balanced Performance",
                "Performance", "Balanced Performance");
        BiosAttribute extra = enumAttr("C2", "Hidden Knob", "Auto", "Auto", "Manual");
        Map<BiosAttributeName, BiosAttribute> registry = new LinkedHashMap<>();
        List.of(controller, target, extra).forEach(attr -> registry.put(attr.name(), attr));
        PageId first = PageId.of("0x1");
        PageId second = PageId.of("0x2");
        Map<PageId, BiosPage> pages = new LinkedHashMap<>();
        pages.put(first, new BiosPage(first, PageId.ROOT, "Advanced", BiosPageFlags.NONE,
                List.of(new BiosAttributeControl(controller.name(), BiosComplexHint.NONE),
                        new BiosAttributeControl(target.name(), BiosComplexHint.NONE)),
                List.of(extra.name()), true));
        pages.put(second, new BiosPage(second, PageId.ROOT, "Boot", BiosPageFlags.NONE, List.of(), List.of(), true));
        BiosDependency rule = new BiosDependency(extra.name(), RedfishMapToProperty.HIDDEN, BiosDependencyCombinator.OR,
                List.of(new BiosDependency.Term(controller.name(), BiosDependencyCondition.EQU, "OS Controls EPB"),
                        new BiosDependency.Term(target.name(), BiosDependencyCondition.EQU, "Performance")));
        return BiosSetupPageResponse.of(new BiosSetupMenu("MS74-HB0", List.of(first, second), pages, registry,
                List.of(rule), List.of()), attr -> true, Map.of());
    }

    private String html(String url, Object... uriVars) throws Exception {
        return mvc.perform(get(url, uriVars)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    /* ─────────────────────────── 목록, 메인보드 선택 ─────────────────────────── */

    @Test
    @DisplayName("GET /provisioning/bios-setting: 목록에 기준 펌웨어 열이 있고 버전과 표지가 보인다")
    void list_rendersBaseFirmwareColumn() throws Exception {
        given(queryService.findAll()).willReturn(List.of(new BiosSettingTemplateSummaryResponse(
                1L, "Rocky9 표준", null, 2L, "MS74-HB0", fw(31L, "F33", LATEST), 3, false, AT)));

        String body = mvc.perform(get("/provisioning/bios-setting"))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/bios-setting-list"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("<th>기준 펌웨어</th>");
        assertThat(body).contains("<code>F33</code>");
        assertThat(body).contains("<span class=\"n-badge n-badge-blue\">최신</span>");
    }

    @Test
    @DisplayName("GET /new: 메인보드 카드. 고를 펌웨어가 있으면 기준 펌웨어 선택 화면으로 가는 링크, 없으면 비활성 카드")
    void boardSelect_rendersCards() throws Exception {
        given(authoringQueryService.findBoards()).willReturn(List.of(
                new BiosSettingBoardCardResponse(2L, "MS74-HB0", "GIGABYTE", true, true),
                new BiosSettingBoardCardResponse(5L, "MD72-HB3", "GIGABYTE", false, true)));

        String body = html("/provisioning/bios-setting/new");

        assertThat(body).contains("href=\"/provisioning/bios-setting/new/2\"");
        assertThat(body).doesNotContain("href=\"/provisioning/bios-setting/new/5\"");
        assertThat(body).contains("BIOS 펌웨어 미승인");
    }

    /* ─────────────────────────── 기준 펌웨어 선택 ─────────────────────────── */

    private BiosTemplateFirmwareSelectResponse select(CopySource copy) {
        return new BiosTemplateFirmwareSelectResponse(2L, "MS74-HB0", List.of(
                new Option(fw(31L, "F33", LATEST), null, AT, false),
                new Option(fw(32L, "F32", DISABLED), null, AT, copy != null),
                new Option(fw(34L, "F34", UNVERIFIED), NOT_APPROVED, null, false),
                new Option(fw(35L, "F35", UNVERIFIED), NOT_APPROVED, null, false)), copy);
    }

    @Test
    @DisplayName("GET /new/{boardModelId}: 승인된 펌웨어만 작성 화면으로 가는 링크가 되고, 고를 수 없는 행은 흐린 줄이며 사유가 그 행의 버전 아래에 있다")
    void firmwareSelect_rendersSelectableRowsAndReasonPerRow() throws Exception {
        given(authoringQueryService.firmwareOptions(2L)).willReturn(select(null));

        String body = mvc.perform(get("/provisioning/bios-setting/new/{b}", 2L))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/bios-setting-firmware-select"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("href=\"/provisioning/bios-setting/new/2/firmware/31\"");
        assertThat(body).contains("href=\"/provisioning/bios-setting/new/2/firmware/32\"");
        assertThat(body).doesNotContain("/firmware/34").doesNotContain("/firmware/35");
        assertThat(body).contains("<span class=\"n-badge n-badge-gray\">미검증</span>");
        assertThat(body).contains("2026-11-30 14:00");
        // 막힌 행마다 버전 아래에 사유가 있다. 표 아래에 모아 한 번 말하지 않는다
        assertThat(body.split(NOT_APPROVED, -1)).hasSize(3);
        assertThat(body).containsPattern("<tr class=\"n-lookup-row-disabled\">\\s*<td>\\s*<code>F34</code>\\s*"
                + "<div class=\"n-option-reason\">" + NOT_APPROVED + "</div>");
        assertThat(body).containsPattern("<tr class=\"n-lookup-row-disabled\">\\s*<td>\\s*<code>F35</code>\\s*"
                + "<div class=\"n-option-reason\">" + NOT_APPROVED + "</div>");
        assertThat(body).doesNotContain("<p class=\"n-hint\">" + NOT_APPROVED);
        assertThat(body).contains("MS74-HB0 메인보드의 기준 펌웨어 선택");
        assertThat(body).doesNotContain("현재 기준");
    }

    @Test
    @DisplayName("GET /{id}/copy: 복제의 기준 펌웨어 선택. 링크에 원본이 붙고 원본의 기준 펌웨어에 표지가 붙는다")
    void copyFirmwareSelect_rendersLinksWithSource() throws Exception {
        given(authoringQueryService.copyFirmwareOptions(7L)).willReturn(select(new CopySource(7L, "Rocky9 표준")));

        String body = mvc.perform(get("/provisioning/bios-setting/{id}/copy", 7L))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/bios-setting-firmware-select"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("href=\"/provisioning/bios-setting/new/2/firmware/31?from=7\"");
        assertThat(body).contains("BIOS 세팅 템플릿 복제");
        assertThat(body).contains("&#39;Rocky9 표준&#39; 템플릿을 복제할 기준 펌웨어 선택");
        assertThat(body).contains("<span class=\"n-badge n-badge-gray\">현재 기준</span>");
        assertThat(body).contains("href=\"/provisioning/bios-setting/7\"");
    }

    @Test
    @DisplayName("GET /new/{boardModelId}: 펌웨어가 하나도 없는 메인보드는 빈 상태를 보인다")
    void firmwareSelect_empty() throws Exception {
        given(authoringQueryService.firmwareOptions(2L))
                .willReturn(new BiosTemplateFirmwareSelectResponse(2L, "MS74-HB0", List.of(), null));

        assertThat(html("/provisioning/bios-setting/new/{b}", 2L)).contains("등록된 BIOS 펌웨어가 없습니다.");
    }

    @Test
    @DisplayName("GET /new/{boardModelId}, /{id}/copy: 없는 메인보드와 없는 템플릿은 404")
    void firmwareSelect_notFound() throws Exception {
        willThrow(new BoardModelNotFoundException(99L)).given(authoringQueryService).firmwareOptions(99L);
        willThrow(new BiosSettingTemplateNotFoundException(99L)).given(authoringQueryService).copyFirmwareOptions(99L);

        mvc.perform(get("/provisioning/bios-setting/new/{b}", 99L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
        mvc.perform(get("/provisioning/bios-setting/{id}/copy", 99L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
    }

    /* ─────────────────────────── 작성, 복제 ─────────────────────────── */

    @Test
    @DisplayName("GET /new/{b}/firmware/{f}: 작성 화면. 기준 펌웨어가 보이고 호환 펌웨어 표는 없다")
    void editor_create_rendersBaseFirmware() throws Exception {
        given(authoringQueryService.createView(2L, 31L, null)).willReturn(new BiosSettingTemplateCreateViewResponse(
                2L, "MS74-HB0", fw(31L, "F33", LATEST), "2026-11-30 업로드", emptyMenu(), null));

        String body = mvc.perform(get("/provisioning/bios-setting/new/{b}/firmware/{f}", 2L, 31L))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/bios-setting-editor"))
                .andExpect(model().attributeExists("bios", "createView"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("data-base-bios-id=\"31\"");
        assertThat(body).contains("data-save-method=\"POST\"");
        assertThat(body).contains("기준 펌웨어").contains("<code>F33</code>").contains("2026-11-30 업로드");
        assertThat(body).doesNotContain("id=\"biosCompat\"").doesNotContain("bios-setting-compat");
        assertThat(body).contains("href=\"/provisioning/bios-setting/new/2\"");
    }

    @Test
    @DisplayName("GET /new/{b}/firmware/{f}: 덧붙인 설정은 화면의 줄 끝에 제목을 단 묶음으로 실리고, 줄이 없는 화면만 빈 상태를 보인다")
    void createForm_rendersAppendedGroup() throws Exception {
        given(authoringQueryService.createView(2L, 31L, null)).willReturn(new BiosSettingTemplateCreateViewResponse(
                2L, "MS74-HB0", fw(31L, "F33", LATEST), "2026-11-30 업로드", menuWithAppended(), null));

        String body = html("/provisioning/bios-setting/new/{b}/firmware/{f}", 2L, 31L);

        int group = body.indexOf("class=\"bios-appended\"");
        assertThat(group).isGreaterThan(body.indexOf("data-attr=\"EagleStream0089\""));
        assertThat(body.indexOf("BIOS 화면에 없던 설정")).isGreaterThan(group);
        assertThat(body).doesNotContain("bios-appended-note");
        assertThat(body.indexOf("data-attr=\"C2\"")).isGreaterThan(group);
        assertThat(body.split("class=\"bios-appended\"", -1)).hasSize(2);
        assertThat(body.split("이 페이지에 표시할 항목이 없습니다.", -1)).hasSize(2);
    }

    @Test
    @DisplayName("GET /new/{b}/firmware/{f}: 놓인 조건부 대상은 한 줄이고 조절 설정과 강제값을 싣는다. 의존 규칙은 항마다 조건과 결합을 싣는다")
    void createForm_rendersConditionalRowAndDependencyTerms() throws Exception {
        given(authoringQueryService.createView(2L, 31L, null)).willReturn(new BiosSettingTemplateCreateViewResponse(
                2L, "MS74-HB0", fw(31L, "F33", LATEST), "2026-11-30 업로드", menuWithAppended(), null));

        String body = html("/provisioning/bios-setting/new/{b}/firmware/{f}", 2L, 31L);

        assertThat(body.split("data-attr=\"EagleStream0089\"", -1)).hasSize(2);
        assertThat(body).contains("data-enable-when=\"EagleStream0088\"").contains("data-enable-value=\"BIOS Controls EPB\"")
                .contains("data-forced=\"Balanced Performance\"");
        assertThat(body.split("class=\"bios-dep\"", -1)).hasSize(3);
        assertThat(body).contains("data-rule=\"0\"").contains("data-to=\"C2\"").contains("data-prop=\"HIDDEN\"")
                .contains("data-op=\"OR\"").contains("data-cond=\"EQU\"")
                .contains("data-from=\"EagleStream0088\"").contains("data-fromval=\"OS Controls EPB\"")
                .contains("data-from=\"EagleStream0089\"").contains("data-fromval=\"Performance\"");
    }

    @Test
    @DisplayName("GET /new/{b}/firmware/{f}?from={id}: 복제. 이름을 채우고 옮긴 값의 수와 옮기지 못한 값을 사유와 함께 알린다")
    void editor_copy_rendersPrefillAndNotCarried() throws Exception {
        given(authoringQueryService.createView(2L, 32L, 7L)).willReturn(new BiosSettingTemplateCreateViewResponse(
                2L, "MS74-HB0", fw(32L, "F32"), "2026-11-30 업로드", emptyMenu(),
                new CopyPrefill(7L, "Rocky9 표준", "Rocky9 표준 복사본", "원본 설명", 1, List.of(
                        new NotCarried("Whitley0012", "SpeedStep", "Disabled(허용 값: Enable, Disable)"),
                        new NotCarried("Gone0001", null, "이 BIOS 에 없는 항목")))));

        String body = html("/provisioning/bios-setting/new/{b}/firmware/{f}?from=7", 2L, 32L);

        assertThat(body).contains("value=\"Rocky9 표준 복사본\"");
        assertThat(body).contains("원본 설명");
        assertThat(body).contains("&#39;Rocky9 표준&#39; 템플릿의 값 1 개를 채웠습니다. 저장해야 새 템플릿이 만들어집니다.");
        assertThat(body).contains("이 펌웨어에 맞지 않는 값 2 개는 옮기지 않았습니다.");
        // 안내 판은 입력 칸과 기준 펌웨어 사이에 선다(구획의 처음이나 끝에 두면 위아래 선과 맞닿는다)
        assertThat(body.indexOf("템플릿의 값 1 개를 채웠습니다")).isBetween(
                body.indexOf("id=\"templateDescription\""), body.indexOf("기준 펌웨어</div>"));
        assertThat(body).contains("<code>Whitley0012</code>").contains("Disabled(허용 값: Enable, Disable)");
        assertThat(body).contains("<code>Gone0001</code>").contains("이 BIOS 에 없는 항목");
        assertThat(body).contains("href=\"/provisioning/bios-setting/7/copy\"");
    }

    @Test
    @DisplayName("GET /new/{b}/firmware/{f}: 다른 메인보드의 펌웨어, 고를 수 없는 펌웨어, 다른 메인보드의 원본은 404")
    void editor_create_notFound() throws Exception {
        willThrow(new BiosNotFoundException(2L, 99L)).given(authoringQueryService).createView(2L, 99L, null);
        willThrow(BiosCatalogNotFoundException.notSelectable(BiosTemplateFirmwareBlock.NOT_APPROVED))
                .given(authoringQueryService).createView(2L, 34L, null);
        willThrow(new BiosSettingTemplateNotFoundException(8L)).given(authoringQueryService).createView(2L, 31L, 8L);

        mvc.perform(get("/provisioning/bios-setting/new/{b}/firmware/{f}", 2L, 99L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
        mvc.perform(get("/provisioning/bios-setting/new/{b}/firmware/{f}", 2L, 34L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
        mvc.perform(get("/provisioning/bios-setting/new/{b}/firmware/{f}?from=8", 2L, 31L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
    }

    /* ─────────────────────────── 상세 ─────────────────────────── */

    private BiosSettingTemplateDetailResponse detail(String editBlockReason, List<CompatibleFirmware> compatible,
                                                     List<StaleEntry> stale) {
        return detail(editBlockReason, null, compatible, stale);
    }

    private BiosSettingTemplateDetailResponse detail(String editBlockReason, String deleteBlockReason,
                                                     List<CompatibleFirmware> compatible, List<StaleEntry> stale) {
        boolean blocked = editBlockReason != null;
        return new BiosSettingTemplateDetailResponse(
                1L, "Rocky9 표준", "설명", 6L, "MS73-HB1",
                blocked ? fw(32L, "F32", UNVERIFIED) : fw(32L, "F32"), blocked ? null : "2026-11-30 업로드",
                compatible, deleteBlockReason, AT, AT, editBlockReason,
                blocked ? List.of() : List.of(new BiosSettingTemplateDetailResponse.Group(
                        "./Advanced/Trusted Computing",
                        List.of(new BiosSettingTemplateDetailResponse.Entry(
                                "TCG003", "TPM State", "select", "비활성", "Disable", "활성", "Enable", true)))),
                stale,
                new BiosSettingTemplateDetailResponse.RedfishPreview(
                        "PATCH", "/redfish/v1/Systems/Self/Bios/SD",
                        "{\n  \"Attributes\" : {\n    \"TCG003\" : \"Enable\"\n  }\n}",
                        true, "/redfish/v1/Systems/Self/Actions/ComputerSystem.Reset",
                        "{\"ResetType\": \"ForceRestart\"}"));
    }

    @Test
    @DisplayName("GET /{id}: 삭제가 막히면 [삭제] 가 비활성이고 서버가 준 사유가 보인다. 막히지 않으면 사유가 없다(HF74)")
    void detail_deleteBlocked() throws Exception {
        String reason = "이 템플릿을 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
        given(queryService.findDetail(1L)).willReturn(detail(null, reason, List.of(), List.of()));
        given(queryService.findDetail(2L)).willReturn(detail(null, null, List.of(), List.of()));

        mvc.perform(get("/provisioning/bios-setting/1").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.matchesPattern("(?s).*data-tooltip=\"" + reason
                        + "\"[^>]*>\\s*<button type=\"button\" id=\"templateDeleteBtn\"[^>]*disabled.*")));
        mvc.perform(get("/provisioning/bios-setting/2").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.matchesPattern(
                        "(?s).*id=\"templateDeleteBtn\"[^>]*disabled.*"))));
    }

    @Test
    @DisplayName("GET /{id}: 상세에 기준 펌웨어와 호환 펌웨어가 보이고, 맞지 않는 호환 펌웨어에 불일치 표지가 붙는다")
    void detail_rendersBaseAndCompatibleFirmwares() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detail(null, List.of(
                new CompatibleFirmware(fw(31L, "F33", LATEST), false),
                new CompatibleFirmware(fw(33L, "F31", DISABLED), true)), List.of()));

        String body = mvc.perform(get("/provisioning/bios-setting/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/bios-setting-detail"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("<th>기준 펌웨어</th>").contains("<th>호환 펌웨어</th>");
        assertThat(body).contains("<code>F32</code>").contains("2026-11-30 업로드");
        assertThat(body).contains("<code>F33</code>").contains("<code>F31</code>");
        assertThat(body.split("<span class=\"n-badge n-badge-orange\">불일치</span>", -1)).hasSize(2);
        assertThat(body).contains("href=\"/provisioning/bios-setting/1/copy\"");
        assertThat(body).contains("href=\"/provisioning/bios-setting/1/edit\"");
        assertThat(body).doesNotContain("기준 펌웨어와 어긋난 값");
    }

    @Test
    @DisplayName("GET /{id}: 호환 펌웨어가 없으면 '-' 로 보인다")
    void detail_noCompatibleFirmware() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detail(null, List.of(), List.of()));

        assertThat(html("/provisioning/bios-setting/{id}", 1L))
                .containsPattern("(?s)<th>호환 펌웨어</th>\\s*<td>\\s*<span>-</span>");
    }

    @Test
    @DisplayName("GET /{id}: 기준 펌웨어와 어긋난 값은 따로 보이고 사유가 붙는다")
    void detail_rendersStaleRowsWithReason() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detail(null, List.of(), List.of(
                new StaleEntry("Whitley0000", "Disabled", "Disabled(허용 값: Disable, Enable)"),
                new StaleEntry("RO1", "On", "이 BIOS 에서 바꿀 수 없는 항목"))));

        String body = html("/provisioning/bios-setting/{id}", 1L);

        assertThat(body).contains("기준 펌웨어와 어긋난 값");
        assertThat(body).contains("Disabled(허용 값: Disable, Enable)").contains("이 BIOS 에서 바꿀 수 없는 항목");
    }

    @Test
    @DisplayName("GET /{id}: 기준 펌웨어를 쓸 수 없으면 사유를 안내 띠로 보이고 [수정] 을 막는다. [복제] 는 열려 있다")
    void detail_editBlocked_rendersReasonAndDisabledEdit() throws Exception {
        String reason = BiosTemplateFirmwareBlock.NOT_APPROVED.baseMessage();
        given(queryService.findDetail(1L)).willReturn(detail(reason, List.of(),
                List.of(new StaleEntry("TCG003", "Enable", null))));

        String body = html("/provisioning/bios-setting/{id}", 1L);

        assertThat(body).contains("class=\"n-alert n-alert-warning\"").contains(reason);
        assertThat(body).contains("<a class=\"n-btn n-btn-secondary n-btn-disabled\" aria-disabled=\"true\">수정</a>");
        assertThat(body).doesNotContain("href=\"/provisioning/bios-setting/1/edit\"");
        assertThat(body).contains("href=\"/provisioning/bios-setting/1/copy\"");
        assertThat(body).contains("<span class=\"n-badge n-badge-gray\">미검증</span>");
        // 대 보지 못한 값은 원래 값 그대로 보이고 어긋난 값 구획은 서지 않는다
        assertThat(body).contains("<code class=\"bsd-attr-name\">TCG003</code>");
        assertThat(body).doesNotContain("기준 펌웨어와 어긋난 값");
    }

    /* ─────────────────────────── 수정 ─────────────────────────── */

    @Test
    @DisplayName("GET /{id}/edit: 수정 화면. 호환 펌웨어 표와 판정 미리 보기 주소, 지금의 호환 목록, 행 틀이 실린다")
    void editForm_rendersCompatibilitySection() throws Exception {
        given(queryService.editorViewFor(1L)).willReturn(new BiosSettingTemplateEditViewResponse(
                1L, "Rocky9 표준", "설명", 6L, "MS73-HB1", fw(32L, "F32"), "2026-11-30 업로드", List.of(31L, 33L),
                4L, emptyMenu()));

        String body = mvc.perform(get("/provisioning/bios-setting/{id}/edit", 1L))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/bios-setting-editor"))
                .andExpect(model().attributeExists("bios", "editTemplate"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("id=\"biosCompat\"");
        // 호환 표는 메타 구획의 아래 선 다음에 따로 선다(판의 테두리와 구획 선이 겹쳐 보이지 않게)
        assertThat(body.indexOf("class=\"bios-setting-compat\"")).isGreaterThan(body.indexOf("기준 펌웨어"));
        assertThat(body.indexOf("id=\"biosCompat\"")).isGreaterThan(body.indexOf("class=\"bios-setting-compat\""));
        // [저장] 은 화면 오른쪽 끝에 있어 사유 말풍선을 오른쪽 끝에 맞춘다
        assertThat(body).contains("id=\"biosSaveWrap\" data-tooltip-align=\"right\"");
        assertThat(body).contains("data-preview-url=\"/provisioning/bios-setting/1/compatibility\"");
        assertThat(body).contains("data-initial-ids=\"31,33\"");
        // 화면을 열 때의 템플릿 버전을 들고 있다가 저장에 싣는다(S25-6)
        assertThat(body).contains("data-template-version=\"4\"");
        assertThat(body).contains("data-save-method=\"PUT\"");
        assertThat(body).contains("id=\"biosCompatRowTemplate\"").contains("id=\"biosCompatDifferenceTemplate\"");
        assertThat(body).contains("value=\"Rocky9 표준\"");
        assertThat(body).doesNotContain("data-base-bios-id");
    }

    @Test
    @DisplayName("GET /{id}/edit: 호환 펌웨어가 없으면 지금의 호환 목록이 비어 실린다")
    void editForm_noCompatible() throws Exception {
        given(queryService.editorViewFor(1L)).willReturn(new BiosSettingTemplateEditViewResponse(
                1L, "Rocky9 표준", "설명", 6L, "MS73-HB1", fw(32L, "F32"), "2026-11-30 업로드", List.of(), 0L, emptyMenu()));

        String body = html("/provisioning/bios-setting/{id}/edit", 1L);

        // 빈 값의 속성은 렌더되지 않는다. 스크립트는 속성이 없으면 빈 목록으로 시작한다
        assertThat(body).contains("id=\"biosCompat\"").doesNotContain("data-initial-ids=\"");
    }

    @Test
    @DisplayName("GET /{id}, /{id}/edit: 없는 id 는 404")
    void detailAndEdit_notFound_returns404() throws Exception {
        willThrow(new BiosSettingTemplateNotFoundException(99L)).given(queryService).findDetail(99L);
        willThrow(new BiosSettingTemplateNotFoundException(99L)).given(queryService).editorViewFor(99L);

        mvc.perform(get("/provisioning/bios-setting/{id}", 99L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
        mvc.perform(get("/provisioning/bios-setting/{id}/edit", 99L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /{id}/edit: 기준 펌웨어를 쓸 수 없게 된 템플릿의 수정 화면은 404")
    void editForm_baseUnusable_returns404() throws Exception {
        willThrow(BiosCatalogNotFoundException.baseUnusable(BiosTemplateFirmwareBlock.IN_TRASH))
                .given(queryService).editorViewFor(1L);

        mvc.perform(get("/provisioning/bios-setting/{id}/edit", 1L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
    }
}
