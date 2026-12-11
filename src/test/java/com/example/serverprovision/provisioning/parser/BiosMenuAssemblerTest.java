package com.example.serverprovision.provisioning.parser;

import com.example.serverprovision.provisioning.domain.BiosMenuCoverage;
import com.example.serverprovision.provisioning.domain.BiosPage;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.PageId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 메뉴 XML 과 속성 JSON 을 편집 화면의 메뉴로 짜는 규칙. 두 파서를 실물로 돌려 조립의 결과를 본다.
 * 탭의 기준, 형제 화면의 보정, 닿는 화면, 덧붙일 화면을 고르는 순서, 자료 대조의 수를 고정한다.
 */
class BiosMenuAssemblerTest {

    private static final String MENU = """
            <SetupData><Platform Guid="G" Handle="0x1"><Pages>
              <Page PageID="0x1" PageParentID="0x0" PageTitle="Advanced" PageFlags="0x0">
                <Control AttributeName="A1" />
                <Control AttributeName="Z9" />
                <Control Type="Submenu" ControlDestPageID="0x10" DisplayName="CPU Configuration" />
                <Control Type="Submenu" ControlDestPageID="0x20" DisplayName="Trusted Computing" />
              </Page>
              <Page PageID="0x10" PageParentID="0x1" PageTitle="CPU Configuration" PageFlags="0x0">
                <Control AttributeName="C1" />
              </Page>
              <Page PageID="0x20" PageParentID="0x1" PageTitle="Trusted Computing" PageFlags="0x0">
                <Control AttributeName="T1" />
              </Page>
              <Page PageID="0x21" PageParentID="0x1" PageTitle="Trusted Computing" PageFlags="0x0">
                <Control AttributeName="T1" />
                <Control AttributeName="T2" />
              </Page>
              <Page PageID="0x2" PageParentID="0x0" PageTitle="Hidden Root" PageFlags="0x1">
                <Control AttributeName="H1" />
              </Page>
              <Page PageID="0x30" PageParentID="0x1" PageTitle="Loose Page" PageFlags="0x0">
                <Control AttributeName="U1" />
              </Page>
            </Pages></Platform></SetupData>
            """;

    private static String attribute(String name, String menuPath) {
        return "{\"AttributeName\":\"" + name + "\",\"Type\":\"Enumeration\",\"DisplayName\":\"" + name + "\","
                + (menuPath == null ? "" : "\"MenuPath\":\"" + menuPath + "\",")
                + "\"ReadOnly\":false,\"ResetRequired\":false,\"DefaultValue\":\"Enabled\","
                + "\"Value\":[{\"ValueName\":\"Enabled\",\"ValueDisplayName\":\"Enabled\"}]}";
    }

    private static BiosSetupMenu assemble(String menuXml, String... attributes) {
        String json = "{\"RegistryEntries\":{\"Attributes\":[" + String.join(",", attributes) + "]}}";
        var registry = new BiosRegistryParser().parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        return new BiosSetupDataParser().parse(
                new ByteArrayInputStream(menuXml.getBytes(StandardCharsets.UTF_8)), registry, "TEST-BOARD");
    }

    private static BiosSetupMenu standard() {
        return assemble(MENU,
                attribute("A1", "./Advanced"),
                attribute("C1", "./Advanced/CPU Configuration"),
                attribute("C2", "./Advanced/CPU Configuration"),
                attribute("T1", "./Advanced/Trusted Computing"),
                attribute("T2", "./Advanced/Trusted Computing"),
                attribute("T3", "./Advanced/Trusted Computing"),
                attribute("H1", "./Hidden Root"),
                attribute("U1", "./Advanced/Loose Page"),
                attribute("D1", "./Advanced/CPU Configuration/Deep/Deeper"),
                attribute("N1", null),
                attribute("X1", "./Nowhere/Else"),
                attribute("S1", "./Advanced/CPU Configuration Extra"));
    }

    private static BiosPage page(BiosSetupMenu menu, String hex) {
        return menu.page(PageId.of(hex)).orElseThrow();
    }

    private static List<BiosAttributeName> names(String... values) {
        return Arrays.stream(values).map(BiosAttributeName::of).toList();
    }

    @Test
    @DisplayName("탭은 부모가 없고 탭에서 숨기라는 표시가 없는 화면이다")
    void menuBarSkipsHiddenRoots() {
        BiosSetupMenu menu = standard();

        assertThat(menu.menuBar()).extracting(BiosPage::title).containsExactly("Advanced");
        assertThat(page(menu, "0x2").isTopLevel()).isTrue();
        assertThat(page(menu, "0x2").isMenuBarTab()).isFalse();
    }

    @Test
    @DisplayName("탭에서 하위 화면으로 가는 줄을 따라 닿는 화면만 닿는 화면이다. 숨은 탭과 줄이 가리키지 않는 화면은 닿지 않는다")
    void reachablePages() {
        BiosSetupMenu menu = standard();

        assertThat(menu.pages().values().stream().filter(BiosPage::reachable).map(p -> p.pageId().hex()))
                .containsExactly("0x1", "0x10", "0x20");
    }

    @Test
    @DisplayName("줄이 가리키는 화면은 같은 부모와 같은 제목의 가리켜지지 않는 형제 화면의 컨트롤을 이어 받는다. 같은 설정은 한 번만 둔다")
    void mergesUntargetedSibling() {
        BiosSetupMenu menu = standard();

        assertThat(page(menu, "0x20").placedAttributes()).isEqualTo(names("T1", "T2"));
        assertThat(page(menu, "0x21").placedAttributes()).isEqualTo(names("T1", "T2"));
    }

    @Test
    @DisplayName("닿는 화면에 놓이지 않은 설정은 메뉴 경로와 제목의 사슬이 같은 닿는 화면에 속성 JSON 의 순서로 덧붙는다")
    void appendsToExactPage() {
        BiosSetupMenu menu = standard();

        assertThat(page(menu, "0x10").appended()).isEqualTo(names("C2", "D1"));
        assertThat(page(menu, "0x20").appended()).isEqualTo(names("T3"));
        assertThat(page(menu, "0x21").appended()).isEmpty();
    }

    @Test
    @DisplayName("사슬이 같은 닿는 화면이 없으면 가장 가까운 닿는 상위 화면에 덧붙는다. 제목의 앞부분만 같은 화면은 상위가 아니다")
    void fallsBackToNearestReachableAncestor() {
        BiosSetupMenu menu = standard();

        // D1 은 0x10 아래의 없는 화면을, U1 은 닿지 않는 화면을, S1 은 제목이 CPU Configuration 으로 시작할 뿐인 없는 화면을 가리킨다.
        assertThat(page(menu, "0x10").appended()).contains(BiosAttributeName.of("D1"));
        assertThat(page(menu, "0x1").appended()).isEqualTo(names("U1", "S1"));
    }

    @Test
    @DisplayName("메뉴 경로가 없거나 가리키는 화면도 상위 화면도 닿지 않으면 덧붙이지 않고 자리를 찾지 못한 설정으로 남긴다")
    void unplaced() {
        assertThat(standard().unplaced()).isEqualTo(names("H1", "N1", "X1"));
    }

    @Test
    @DisplayName("자료 대조의 수: 닿는 화면에 놓인 것, 덧붙인 것, 자리를 찾지 못한 것, 속성 JSON 에 없는 것")
    void coverage() {
        assertThat(standard().coverage()).isEqualTo(new BiosMenuCoverage(4, 5, 3, 1));
    }

    @Test
    @DisplayName("메뉴 경로가 하나도 없는 자료는 덧붙는 것이 없어 받은 메뉴 XML 그대로다")
    void noMenuPathAppendsNothing() {
        BiosSetupMenu menu = assemble(MENU, attribute("A1", null), attribute("C1", null), attribute("C2", null));

        assertThat(menu.pages().values()).allSatisfy(p -> assertThat(p.appended()).isEmpty());
        assertThat(menu.unplaced()).isEqualTo(names("C2"));
        assertThat(menu.coverage()).isEqualTo(new BiosMenuCoverage(2, 0, 1, 3));
    }

    @Test
    @DisplayName("조절 설정이 닿는 화면에 놓여 있으면 그 뒤에 조건부로 덧붙을 설정은 메뉴 경로로 덧붙이지 않는다")
    void conditionalTargetIsNotAppendedTwice() {
        String xml = MENU.replace("<Control AttributeName=\"C1\" />",
                "<Control AttributeName=\"C1\" /><Control AttributeName=\"EagleStream0088\" />");
        BiosSetupMenu menu = assemble(xml,
                attribute("C1", "./Advanced/CPU Configuration"),
                attribute("EagleStream0088", "./Advanced/CPU Configuration"),
                attribute("EagleStream0089", "./Advanced/CPU Configuration"));

        assertThat(page(menu, "0x10").appended()).isEmpty();
        assertThat(menu.unplaced()).isEmpty();
    }

    @Test
    @DisplayName("조절 설정이 닿는 화면에 없으면 조건부 덧붙임의 대상도 메뉴 경로로 덧붙인다")
    void conditionalTargetWithoutControllerIsAppended() {
        BiosSetupMenu menu = assemble(MENU,
                attribute("C1", "./Advanced/CPU Configuration"),
                attribute("EagleStream0089", "./Advanced/CPU Configuration"));

        assertThat(page(menu, "0x10").appended()).isEqualTo(names("EagleStream0089"));
    }

    @Test
    @DisplayName("부모의 고리가 있는 자료에서도 멈추지 않는다. 고리 안의 화면은 닿지 않고 덧붙일 자리도 되지 않는다")
    void parentCycleTerminates() {
        String xml = """
                <SetupData><Platform><Pages>
                  <Page PageID="0x1" PageParentID="0x0" PageTitle="Advanced" PageFlags="0x0">
                    <Control AttributeName="A1" />
                  </Page>
                  <Page PageID="0x5" PageParentID="0x6" PageTitle="Loop A" PageFlags="0x0" />
                  <Page PageID="0x6" PageParentID="0x5" PageTitle="Loop B" PageFlags="0x0" />
                </Pages></Platform></SetupData>
                """;
        BiosSetupMenu menu = assemble(xml, attribute("A1", "./Advanced"), attribute("L1", "./Loop A/Loop B"));

        assertThat(menu.unplaced()).isEqualTo(names("L1"));
    }
}
