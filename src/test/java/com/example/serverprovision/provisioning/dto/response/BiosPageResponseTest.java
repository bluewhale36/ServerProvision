package com.example.serverprovision.provisioning.dto.response;

import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosAttributeControl;
import com.example.serverprovision.provisioning.domain.BiosControl;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.example.serverprovision.support.BiosTemplateFixtures.enumAttr;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 편집 화면의 한 화면을 줄로 만드는 규칙. 덧붙인 묶음의 줄과 조건부 덧붙임의 줄이 겹치지 않는 것을 고정한다.
 */
class BiosPageResponseTest {

    private static final PageId PAGE = PageId.of("0x10");
    private static final BiosAttribute CONTROLLER = enumAttr("EagleStream0088", "Power Performance Tuning",
            "OS Controls EPB", "OS Controls EPB", "BIOS Controls EPB");
    private static final BiosAttribute TARGET = enumAttr("EagleStream0089", "ENERGY_PERF_BIAS_CFG mode",
            "Balanced Performance", "Performance", "Balanced Performance");
    private static final BiosAttribute PLAIN = enumAttr("C1", "SpeedStep", "Enabled", "Enabled", "Disabled");
    private static final BiosAttribute EXTRA = enumAttr("C2", "Hidden Knob", "Auto", "Auto", "Manual");

    private static BiosSetupMenu menu(List<BiosAttribute> placed, List<BiosAttribute> appended, BiosAttribute... registry) {
        Map<BiosAttributeName, BiosAttribute> byName = new LinkedHashMap<>();
        Arrays.stream(registry).forEach(attr -> byName.put(attr.name(), attr));
        List<BiosControl> controls = new ArrayList<>();
        placed.forEach(attr -> controls.add(new BiosAttributeControl(attr.name(), BiosComplexHint.NONE)));
        BiosPage page = new BiosPage(PAGE, PageId.ROOT, "CPU Configuration", BiosPageFlags.NONE, List.copyOf(controls),
                appended.stream().map(BiosAttribute::name).toList(), true);
        BiosDependency rule = new BiosDependency(PLAIN.name(), RedfishMapToProperty.HIDDEN, BiosDependencyCombinator.OR,
                List.of(new BiosDependency.Term(CONTROLLER.name(), BiosDependencyCondition.EQU, "OS Controls EPB"),
                        new BiosDependency.Term(EXTRA.name(), BiosDependencyCondition.EQU, "Manual")));
        return new BiosSetupMenu("TEST-BOARD", List.of(PAGE), Map.of(PAGE, page), byName, List.of(rule), List.of());
    }

    private static BiosPageResponse render(BiosSetupMenu menu, Map<BiosAttributeName, String> stored) {
        return BiosPageResponse.of(menu.page(PAGE).orElseThrow(), menu, attr -> true, stored);
    }

    private static List<BiosWidgetRowResponse> widgets(BiosPageResponse page) {
        return page.rows().stream().map(BiosWidgetRowResponse.class::cast).toList();
    }

    @Test
    @DisplayName("덧붙인 설정은 화면의 줄과 따로 실리고 저장한 값이 채워진다. 조건부 표시는 없다")
    void appendedRows() {
        BiosPageResponse page = render(menu(List.of(PLAIN), List.of(EXTRA), PLAIN, EXTRA), Map.of(EXTRA.name(), "Manual"));

        assertThat(widgets(page)).extracting(BiosWidgetRowResponse::attributeName).containsExactly("C1");
        assertThat(page.appendedRows()).extracting(BiosWidgetRowResponse::attributeName).containsExactly("C2");
        assertThat(page.appendedRows().getFirst().storedValue()).isEqualTo("Manual");
        assertThat(page.appendedRows().getFirst().conditional()).isNull();
        assertThat(page.hasNoRows()).isFalse();
    }

    @Test
    @DisplayName("덧붙인 줄은 들여쓰지 않는다. 같은 설정이 메뉴 XML 에 놓인 줄이면 이름 앞의 공백만큼 들여쓴다")
    void appendedRowsAreNotIndented() {
        BiosAttribute nested = enumAttr("C3", "  Nested Knob", "Auto", "Auto", "Manual");

        BiosPageResponse placed = render(menu(List.of(nested), List.of(), nested), Map.of());
        BiosPageResponse appended = render(menu(List.of(), List.of(nested), nested), Map.of());

        assertThat(widgets(placed).getFirst().indentDepth()).isPositive();
        assertThat(appended.appendedRows().getFirst().indentDepth()).isZero();
        assertThat(appended.appendedRows().getFirst().displayName()).isEqualTo("Nested Knob");
    }

    @Test
    @DisplayName("화면에 내지 않는 설정은 덧붙인 줄에서도 빠진다. 줄이 하나도 없으면 빈 화면이다")
    void appendedRowsRespectFilter() {
        BiosSetupMenu menu = menu(List.of(), List.of(EXTRA), EXTRA);

        BiosPageResponse page = BiosPageResponse.of(menu.page(PAGE).orElseThrow(), menu, attr -> false, Map.of());

        assertThat(page.appendedRows()).isEmpty();
        assertThat(page.hasNoRows()).isTrue();
    }

    @Test
    @DisplayName("조건부 덧붙임의 대상이 조절 설정과 같은 화면에 놓여 있으면 새 줄을 덧붙이지 않고 놓인 줄이 조건부로 움직인다")
    void placedTargetBecomesConditional() {
        BiosPageResponse page = render(menu(List.of(CONTROLLER, TARGET), List.of(), CONTROLLER, TARGET), Map.of());

        assertThat(widgets(page)).extracting(BiosWidgetRowResponse::attributeName)
                .containsExactly("EagleStream0088", "EagleStream0089");
        BiosWidgetRowResponse.ConditionalEnable conditional = widgets(page).get(1).conditional();
        assertThat(conditional.controllerAttribute()).isEqualTo("EagleStream0088");
        assertThat(conditional.enableValue()).isEqualTo("BIOS Controls EPB");
        assertThat(conditional.forcedValue()).isEqualTo("Balanced Performance");
    }

    @Test
    @DisplayName("대상이 화면에 놓여 있지 않으면 조절 설정의 바로 뒤에 조건부 줄을 덧붙인다")
    void missingTargetIsInjectedAfterController() {
        BiosPageResponse page = render(menu(List.of(CONTROLLER, PLAIN), List.of(), CONTROLLER, TARGET, PLAIN), Map.of());

        assertThat(widgets(page)).extracting(BiosWidgetRowResponse::attributeName)
                .containsExactly("EagleStream0088", "EagleStream0089", "C1");
        assertThat(widgets(page).get(1).conditional()).isNotNull();
    }

    @Test
    @DisplayName("대상이 조절 설정 없는 화면에 놓여 있으면 보통 줄이다")
    void placedTargetWithoutControllerIsPlain() {
        BiosPageResponse page = render(menu(List.of(TARGET), List.of(), CONTROLLER, TARGET), Map.of());

        assertThat(widgets(page)).hasSize(1);
        assertThat(widgets(page).getFirst().conditional()).isNull();
    }

    @Test
    @DisplayName("메뉴 응답: 덧붙인 줄도 선택 칸이 놓인 설정으로 세고, 의존 규칙은 항과 결합을 싣는다")
    void setupPageResponse() {
        BiosSetupPageResponse response = BiosSetupPageResponse.of(
                menu(List.of(PLAIN, CONTROLLER), List.of(EXTRA), PLAIN, CONTROLLER, EXTRA), attr -> true, Map.of());

        assertThat(response.widgetAttributeNames()).containsExactlyInAnyOrder("C1", "EagleStream0088", "C2");
        assertThat(response.dependencies()).containsExactly(new BiosSetupPageResponse.DependencyView("C1", "HIDDEN", "OR",
                List.of(new BiosSetupPageResponse.TermView("EagleStream0088", "EQU", "OS Controls EPB"),
                        new BiosSetupPageResponse.TermView("C2", "EQU", "Manual"))));
    }
}
