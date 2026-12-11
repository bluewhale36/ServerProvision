package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.domain.enums.BiosDependencyCondition;
import com.example.serverprovision.provisioning.domain.BiosDependency;
import com.example.serverprovision.provisioning.domain.enums.RedfishMapToProperty;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser.ParsedRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BiosRegistryComparisonTest {

    private static final BiosDependency HIDE = BiosDependency.single(BiosAttributeName.of("B"), RedfishMapToProperty.HIDDEN,
            new BiosDependency.Term(BiosAttributeName.of("A"), BiosDependencyCondition.EQU, "Enabled"));
    private static final BiosDependency GRAY = BiosDependency.single(BiosAttributeName.of("C"), RedfishMapToProperty.GRAYOUT,
            new BiosDependency.Term(BiosAttributeName.of("A"), BiosDependencyCondition.EQU, "Disabled"));

    private static ParsedRegistry registry(String... attributes) {
        String json = "{\"RegistryEntries\":{\"Attributes\":[" + String.join(",", attributes) + "]}}";
        return new BiosRegistryParser().parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    private static String attribute(String name, String defaultValue) {
        return "{\"AttributeName\":\"" + name + "\",\"Type\":\"Enumeration\",\"DisplayName\":\"" + name
                + "\",\"ReadOnly\":false,\"ResetRequired\":false,\"DefaultValue\":\"" + defaultValue
                + "\",\"Value\":[{\"ValueName\":\"Enabled\",\"ValueDisplayName\":\"Enabled\"},"
                + "{\"ValueName\":\"Disabled\",\"ValueDisplayName\":\"Disabled\"}]}";
    }

    @Test
    @DisplayName("속성이 같으면 놓인 순서가 달라도 차이가 없다")
    void sameAttributes_differentOrder() {
        BiosRegistryComparison comparison = BiosRegistryComparison.between(
                registry(attribute("A", "Enabled"), attribute("B", "Disabled")),
                registry(attribute("B", "Disabled"), attribute("A", "Enabled")));

        assertThat(comparison.none()).isTrue();
        assertThat(comparison.summary()).isEmpty();
    }

    @Test
    @DisplayName("더해진 속성, 빠진 속성, 바뀐 속성을 따로 세고 한 문장으로 적는다")
    void countsAddedRemovedChanged() {
        BiosRegistryComparison comparison = BiosRegistryComparison.between(
                registry(attribute("A", "Enabled"), attribute("B", "Disabled"), attribute("C", "Enabled")),
                registry(attribute("A", "Disabled"), attribute("B", "Disabled"), attribute("D", "Enabled"),
                        attribute("E", "Enabled")));

        assertThat(comparison).isEqualTo(new BiosRegistryComparison(2, 1, 1, false));
        assertThat(comparison.summary()).isEqualTo("더해진 속성 2개, 빠진 속성 1개, 바뀐 속성 1개가 있습니다.");
    }

    @Test
    @DisplayName("의존 규칙은 순서만 다르면 같다고 보고, 규칙이 다르면 다르다고 적는다")
    void dependencies_orderInsensitive() {
        ParsedRegistry attributes = registry(attribute("A", "Enabled"));
        ParsedRegistry base = new ParsedRegistry(attributes.attributes(), List.of(HIDE, GRAY));

        assertThat(BiosRegistryComparison.between(base,
                new ParsedRegistry(attributes.attributes(), List.of(GRAY, HIDE))).none()).isTrue();

        BiosRegistryComparison differs = BiosRegistryComparison.between(base,
                new ParsedRegistry(attributes.attributes(), List.of(HIDE)));
        assertThat(differs.none()).isFalse();
        assertThat(differs.summary()).isEqualTo("의존 규칙이 다릅니다.");
    }

    @Test
    @DisplayName("속성도 의존 규칙도 다르면 두 문장을 잇는다")
    void attributesAndDependencies() {
        ParsedRegistry one = registry(attribute("A", "Enabled"));
        ParsedRegistry other = registry(attribute("A", "Disabled"));

        assertThat(BiosRegistryComparison.between(new ParsedRegistry(one.attributes(), List.of(HIDE)),
                new ParsedRegistry(other.attributes(), List.of())).summary())
                .isEqualTo("바뀐 속성 1개가 있습니다. 의존 규칙이 다릅니다.");
    }
}
