package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.biossetting.enums.BiosStaleKind;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 맞지 않는 값 한 건을 차단 사유에 넣을 한 줄로 만든다. 속성 이름만으로는 운영자가 어느 설정인지 알 수 없어
 * BIOS 화면에 보이는 이름을 앞에 붙인다.
 */
class BiosStaleValueTest {

    private static final BiosAttributeName TERMINAL = BiosAttributeName.of("TER012");

    private static Map<BiosAttributeName, BiosAttribute> registryNaming(String displayName) {
        BiosAttribute attribute = new BiosAttribute(TERMINAL, BiosAttributeType.ENUMERATION, displayName, null, null,
                false, false, "VT100", List.of(new BiosEnumOption("VT100", "VT100"), new BiosEnumOption("VT-UTF8", "VT-UTF8")),
                null, null);
        return Map.of(TERMINAL, attribute);
    }

    @Test
    @DisplayName("화면 이름, 속성 이름, 사유를 잇는다")
    void lineIn_joinsDisplayNameAttributeNameAndDetail() {
        BiosStaleValue stale = new BiosStaleValue(TERMINAL, "ANSI", BiosStaleKind.VALUE_NOT_ALLOWED, List.of("VT100", "VT-UTF8"));

        assertThat(stale.lineIn(registryNaming("Terminal Type"))).isEqualTo("Terminal Type TER012 ANSI(허용 값: VT100, VT-UTF8)");
    }

    @Test
    @DisplayName("그 속성 JSON 에 속성이 없으면 화면 이름 없이 속성 이름과 사유만 쓴다")
    void lineIn_withoutAttribute_omitsDisplayName() {
        BiosStaleValue stale = new BiosStaleValue(TERMINAL, "ANSI", BiosStaleKind.MISSING_ATTRIBUTE, List.of());

        assertThat(stale.lineIn(Map.of())).isEqualTo("TER012 이 BIOS 에 없는 항목");
    }

    @Test
    @DisplayName("화면 이름 앞에 붙은 들여쓰기 공백은 떼고, 화면 이름이 비어 있으면 붙이지 않는다")
    void lineIn_trimsAndSkipsBlankDisplayName() {
        BiosStaleValue stale = new BiosStaleValue(TERMINAL, "ANSI", BiosStaleKind.READ_ONLY, List.of());

        assertThat(stale.lineIn(registryNaming("  Terminal Type"))).isEqualTo("Terminal Type TER012 이 BIOS 에서 바꿀 수 없는 항목");
        assertThat(stale.lineIn(registryNaming("   "))).isEqualTo("TER012 이 BIOS 에서 바꿀 수 없는 항목");
        assertThat(stale.lineIn(registryNaming(null))).isEqualTo("TER012 이 BIOS 에서 바꿀 수 없는 항목");
    }
}
