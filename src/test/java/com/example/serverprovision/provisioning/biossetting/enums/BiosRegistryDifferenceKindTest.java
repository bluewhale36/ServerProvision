package com.example.serverprovision.provisioning.biossetting.enums;

import com.example.serverprovision.provisioning.biossetting.vo.BiosRegistryDifference;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import com.example.serverprovision.provisioning.domain.vo.IntegerBounds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 두 펌웨어의 속성 JSON 이 한 속성에서 다른 방식 여섯 가지. 상수마다 판정과 양쪽 값의 표기를 본다. */
class BiosRegistryDifferenceKindTest {

    private static final BiosAttributeName NAME = BiosAttributeName.of("Whitley0030");

    private static BiosAttribute enumAttr(boolean readOnly, String defaultValue, String... options) {
        return new BiosAttribute(NAME, BiosAttributeType.ENUMERATION, "  Quiet Boot", null, null, readOnly, false,
                defaultValue, Arrays.stream(options).map(o -> new BiosEnumOption(o, o)).toList(), null, null);
    }

    private static BiosAttribute intAttr(String defaultValue, long lower, long upper) {
        return new BiosAttribute(NAME, BiosAttributeType.INTEGER, "Quiet Boot", null, null, false, false,
                defaultValue, List.of(), new IntegerBounds(lower, upper, 1), null);
    }

    /** 한 속성에서 걸리는 종류들. */
    private static List<BiosRegistryDifferenceKind> kindsOf(BiosAttribute base, BiosAttribute firmware) {
        return Arrays.stream(BiosRegistryDifferenceKind.values())
                .filter(kind -> kind.between(NAME, base, firmware).isPresent())
                .toList();
    }

    @Test
    @DisplayName("양쪽이 같으면 어느 종류도 걸리지 않는다")
    void identical_noDifference() {
        BiosAttribute same = enumAttr(false, "Enabled", "Enabled", "Disabled");

        assertThat(kindsOf(same, enumAttr(false, "Enabled", "Enabled", "Disabled"))).isEmpty();
    }

    @Test
    @DisplayName("이 펌웨어에만 있는 항목과 이 펌웨어에 없는 항목: 견줄 값이 없고 화면 이름은 있는 쪽에서 가져온다")
    void presenceKinds() {
        BiosAttribute attr = enumAttr(false, "Enabled", "Enabled", "Disabled");

        BiosRegistryDifference only = BiosRegistryDifferenceKind.ONLY_IN_FIRMWARE.between(NAME, null, attr).orElseThrow();
        BiosRegistryDifference missing = BiosRegistryDifferenceKind.MISSING_IN_FIRMWARE.between(NAME, attr, null).orElseThrow();

        assertThat(kindsOf(null, attr)).containsExactly(BiosRegistryDifferenceKind.ONLY_IN_FIRMWARE);
        assertThat(kindsOf(attr, null)).containsExactly(BiosRegistryDifferenceKind.MISSING_IN_FIRMWARE);
        assertThat(only.displayName()).isEqualTo("Quiet Boot");
        assertThat(only.baseValue()).isNull();
        assertThat(only.firmwareValue()).isNull();
        assertThat(missing.displayName()).isEqualTo("Quiet Boot");
        assertThat(only.kind().label()).isEqualTo("이 펌웨어에만 있는 항목");
        assertThat(missing.kind().label()).isEqualTo("이 펌웨어에 없는 항목");
    }

    @Test
    @DisplayName("허용 값 차이: 선택지가 다르면 양쪽 선택지를 쉼표로 이어 보인다")
    void allowedValues() {
        BiosRegistryDifference difference = BiosRegistryDifferenceKind.ALLOWED_VALUES
                .between(NAME, enumAttr(false, "UEFI", "UEFI", "Legacy"), enumAttr(false, "UEFI", "UEFI")).orElseThrow();

        assertThat(difference.baseValue()).isEqualTo("UEFI, Legacy");
        assertThat(difference.firmwareValue()).isEqualTo("UEFI");
        assertThat(difference.kind().label()).isEqualTo("허용 값 차이");
    }

    @Test
    @DisplayName("기본값 차이: 기본값이 없는 쪽은 '-' 로 보인다")
    void defaultValue() {
        BiosRegistryDifference changed = BiosRegistryDifferenceKind.DEFAULT_VALUE
                .between(NAME, enumAttr(false, "Enabled", "Enabled", "Disabled"), enumAttr(false, "Disabled", "Enabled", "Disabled"))
                .orElseThrow();
        BiosRegistryDifference dropped = BiosRegistryDifferenceKind.DEFAULT_VALUE
                .between(NAME, enumAttr(false, "Enabled", "Enabled", "Disabled"), enumAttr(false, null, "Enabled", "Disabled"))
                .orElseThrow();

        assertThat(changed.baseValue()).isEqualTo("Enabled");
        assertThat(changed.firmwareValue()).isEqualTo("Disabled");
        assertThat(dropped.firmwareValue()).isEqualTo("-");
        assertThat(changed.kind().label()).isEqualTo("기본값 차이");
    }

    @Test
    @DisplayName("변경 가능 여부 차이: 한쪽만 읽기 전용이면 걸린다")
    void readOnly() {
        BiosRegistryDifference difference = BiosRegistryDifferenceKind.READ_ONLY
                .between(NAME, enumAttr(false, "Enabled", "Enabled", "Disabled"), enumAttr(true, "Enabled", "Enabled", "Disabled"))
                .orElseThrow();

        assertThat(difference.baseValue()).isEqualTo("변경 가능");
        assertThat(difference.firmwareValue()).isEqualTo("변경 불가");
        assertThat(difference.kind().label()).isEqualTo("변경 가능 여부 차이");
    }

    @Test
    @DisplayName("종류 차이: 종류가 다르면 허용 값과 기본값은 따로 걸리지 않는다. 종류 차이 한 건이 말한다")
    void typeSuppressesValueKinds() {
        BiosAttribute base = enumAttr(false, "Enabled", "Enabled", "Disabled");
        BiosAttribute firmware = intAttr("5", 0, 10);

        assertThat(kindsOf(base, firmware)).containsExactly(BiosRegistryDifferenceKind.TYPE);
        BiosRegistryDifference difference = BiosRegistryDifferenceKind.TYPE.between(NAME, base, firmware).orElseThrow();
        assertThat(difference.baseValue()).isEqualTo("선택 항목");
        assertThat(difference.firmwareValue()).isEqualTo("숫자");
    }

    @Test
    @DisplayName("한 속성이 여러 방식으로 다르면 종류마다 한 건씩 낸다")
    void severalKindsAtOnce() {
        assertThat(kindsOf(enumAttr(false, "Enabled", "Enabled", "Disabled"), enumAttr(true, "Enable", "Enable", "Disable")))
                .containsExactly(BiosRegistryDifferenceKind.ALLOWED_VALUES, BiosRegistryDifferenceKind.DEFAULT_VALUE,
                        BiosRegistryDifferenceKind.READ_ONLY);
    }
}
