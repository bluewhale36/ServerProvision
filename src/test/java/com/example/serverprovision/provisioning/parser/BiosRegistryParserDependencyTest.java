package com.example.serverprovision.provisioning.parser;

import com.example.serverprovision.provisioning.domain.BiosDependency;
import com.example.serverprovision.provisioning.domain.enums.BiosDependencyCombinator;
import com.example.serverprovision.provisioning.domain.enums.BiosDependencyCondition;
import com.example.serverprovision.provisioning.domain.enums.RedfishMapToProperty;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 속성 JSON 의 의존 규칙 읽기. 평가할 수 없는 규칙은 만들지 않는다는 것이 이 테스트가 고정하는 것이다.
 * 잘못 읽은 규칙은 편집 화면에서 설정을 숨기고, 숨은 설정의 값은 저장에서 빠진다.
 */
class BiosRegistryParserDependencyTest {

    private final BiosRegistryParser parser = new BiosRegistryParser();

    private static String term(String from, String condition, String value, String mapTerms) {
        return "{\"MapFromAttribute\":\"" + from + "\",\"MapFromProperty\":\"CurrentValue\","
                + (condition == null ? "" : "\"MapFromCondition\":\"" + condition + "\",")
                + (mapTerms == null ? "" : "\"MapTerms\":\"" + mapTerms + "\",")
                + "\"MapFromValue\":\"" + value + "\"}";
    }

    private static String rule(String to, String property, String... terms) {
        return "{\"DependencyFor\":\"" + to + "\",\"Type\":\"Map\",\"Dependency\":{\"MapFrom\":["
                + String.join(",", terms) + "],\"MapToAttribute\":\"" + to + "\",\"MapToProperty\":\"" + property
                + "\",\"MapToValue\":true}}";
    }

    private List<BiosDependency> parse(String... rules) {
        String attributes = String.join(",", Arrays.stream(new String[]{"A", "B", "C", "T"})
                .map(name -> "{\"AttributeName\":\"" + name + "\",\"Type\":\"Enumeration\",\"DisplayName\":\"" + name
                        + "\",\"ReadOnly\":false,\"ResetRequired\":false,\"DefaultValue\":\"Enabled\",\"Value\":[{\"ValueName\":\"Enabled\",\"ValueDisplayName\":\"Enabled\"}]}")
                .toList());
        String json = "{\"RegistryEntries\":{\"Attributes\":[" + attributes + "],\"Dependencies\":["
                + String.join(",", rules) + "]}}";
        return parser.parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))).dependencies();
    }

    private static BiosDependency.Term equ(String from, String value) {
        return new BiosDependency.Term(BiosAttributeName.of(from), BiosDependencyCondition.EQU, value);
    }

    @Test
    @DisplayName("항이 하나고 조건이 EQU 면 규칙이 된다. 조건이 적혀 있지 않아도 EQU 로 본다")
    void singleEqu() {
        List<BiosDependency> rules = parse(
                rule("T", "Hidden", term("A", "EQU", "Disabled", null)),
                rule("T", "GrayOut", term("B", null, "Auto", null)));

        assertThat(rules).containsExactly(
                BiosDependency.single(BiosAttributeName.of("T"), RedfishMapToProperty.HIDDEN, equ("A", "Disabled")),
                BiosDependency.single(BiosAttributeName.of("T"), RedfishMapToProperty.GRAYOUT, equ("B", "Auto")));
    }

    @Test
    @DisplayName("NEQ 조건과 모르는 조건의 규칙은 만들지 않는다")
    void unevaluableConditionIsDropped() {
        assertThat(parse(
                rule("T", "GrayOut", term("A", "NEQ", "Enabled", null)),
                rule("T", "Hidden", term("A", "GTR", "3", null)))).isEmpty();
    }

    @Test
    @DisplayName("OR 로 이은 규칙은 항을 모두 싣는다. 결합은 항에 적힌 MapTerms 에서 읽는다")
    void orRule() {
        List<BiosDependency> rules = parse(rule("T", "Hidden",
                term("A", "EQU", "Disabled", null), term("B", "EQU", "Auto", "OR")));

        assertThat(rules).containsExactly(new BiosDependency(BiosAttributeName.of("T"), RedfishMapToProperty.HIDDEN,
                BiosDependencyCombinator.OR, List.of(equ("A", "Disabled"), equ("B", "Auto"))));
    }

    @Test
    @DisplayName("OR 규칙에 평가할 수 없는 항이 섞이면 평가할 수 있는 항만 남긴다")
    void orRuleKeepsEvaluableTerms() {
        List<BiosDependency> rules = parse(rule("T", "Hidden",
                term("A", "NEQ", "Disabled", null), term("B", "EQU", "Auto", "OR")));

        assertThat(rules).hasSize(1);
        assertThat(rules.getFirst().terms()).containsExactly(equ("B", "Auto"));
        assertThat(rules.getFirst().combinator()).isEqualTo(BiosDependencyCombinator.OR);
    }

    @Test
    @DisplayName("값이 적혀 있지 않은 항은 평가에서 뺀다. OR 규칙은 값이 있는 항만으로 선다")
    void termWithoutValueIsSkipped() {
        String valueless = "{\"MapFromAttribute\":\"A\",\"MapFromProperty\":\"CurrentValue\","
                + "\"MapFromCondition\":\"EQU\",\"MapTerms\":\"OR\"}";

        List<BiosDependency> rules = parse(rule("T", "Hidden", term("A", "EQU", "Disabled", null), valueless));

        assertThat(rules).hasSize(1);
        assertThat(rules.getFirst().terms()).containsExactly(equ("A", "Disabled"));
    }

    @Test
    @DisplayName("AND 규칙은 항을 모두 평가할 수 있어야 한다. 하나라도 못 하면 규칙을 만들지 않는다")
    void andRuleNeedsEveryTerm() {
        assertThat(parse(rule("T", "Hidden",
                term("A", "EQU", "Disabled", null), term("B", "EQU", "Auto", "AND")))).hasSize(1);
        assertThat(parse(rule("T", "Hidden",
                term("A", "NEQ", "Disabled", null), term("B", "EQU", "Auto", "AND")))).isEmpty();
    }

    @Test
    @DisplayName("항이 여럿인데 결합이 적혀 있지 않거나 서로 다르거나 모르는 결합이면 규칙을 만들지 않는다")
    void ambiguousCombinatorIsDropped() {
        assertThat(parse(rule("T", "Hidden",
                term("A", "EQU", "Disabled", null), term("B", "EQU", "Auto", null)))).isEmpty();
        assertThat(parse(rule("T", "Hidden", term("A", "EQU", "Disabled", null),
                term("B", "EQU", "Auto", "OR"), term("C", "EQU", "Auto", "AND")))).isEmpty();
        assertThat(parse(rule("T", "Hidden",
                term("A", "EQU", "Disabled", null), term("B", "EQU", "Auto", "XOR")))).isEmpty();
    }

    @Test
    @DisplayName("속성 JSON 에 없는 대상, 없는 조절 설정, 모르는 동작의 규칙은 만들지 않는다")
    void unknownPartsAreDropped() {
        assertThat(parse(
                rule("Missing", "Hidden", term("A", "EQU", "Disabled", null)),
                rule("T", "Hidden", term("Missing", "EQU", "Disabled", null)),
                rule("T", "ReadOnly", term("A", "EQU", "Disabled", null)))).isEmpty();
    }
}
