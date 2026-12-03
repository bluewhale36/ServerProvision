package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import com.example.serverprovision.provisioning.exception.InvalidBiosValueException;
import com.example.serverprovision.provisioning.exception.UnknownBiosAttributeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 편집 화면이 보낸 변경분을 검증하고 타입을 입히는 규칙. 저장과 판정 미리 보기가 함께 쓴다.
 * 두 쓰임의 차이는 변경분이 하나도 없을 때뿐이다.
 */
class BiosTemplateValueCoercerTest {

    private final BiosTemplateValueCoercer coercer = new BiosTemplateValueCoercer();

    private static BiosSetupMenu menu(boolean readOnly) {
        BiosAttribute attr = new BiosAttribute(BiosAttributeName.of("E1"), BiosAttributeType.ENUMERATION, "SpeedStep",
                null, null, readOnly, false, "Enabled",
                List.of(new BiosEnumOption("Enabled", "Enabled"), new BiosEnumOption("Disabled", "Disabled")), null, null);
        return new BiosSetupMenu("MS74-HB0", List.of(), Map.of(), Map.of(attr.name(), attr), List.of());
    }

    @Test
    @DisplayName("변경분이 있으면 저장용과 미리 보기용이 같은 값을 낸다")
    void bothAgreeWhenValuesExist() {
        BiosSettingValues forSave = coercer.coerce(menu(false), Map.of("E1", "Disabled"));
        Optional<BiosSettingValues> forPreview = coercer.coerceIfAny(menu(false), Map.of("E1", "Disabled"));

        assertThat(forPreview).contains(forSave);
        assertThat(forSave.entries().get(BiosAttributeName.of("E1")).jsonValue()).isEqualTo("Disabled");
    }

    @Test
    @DisplayName("변경분이 없으면 저장용은 400, 미리 보기용은 빈 값이다")
    void emptyDiff() {
        assertThatThrownBy(() -> coercer.coerce(menu(false), Map.of()))
                .isInstanceOf(InvalidBiosValueException.class)
                .hasMessageContaining("변경된 속성이 없습니다");
        assertThat(coercer.coerceIfAny(menu(false), Map.of())).isEmpty();
        // 읽기 전용만 보낸 요청도 남는 것이 없다
        assertThat(coercer.coerceIfAny(menu(true), Map.of("E1", "Disabled"))).isEmpty();
    }

    @Test
    @DisplayName("미리 보기도 저장과 같은 검증을 한다: 없는 속성 404, 허용 값이 아닌 값 400, 빈 키 400")
    void previewValidatesLikeSave() {
        Map<String, String> blankKey = new HashMap<>();
        blankKey.put(" ", "x");

        assertThatThrownBy(() -> coercer.coerceIfAny(menu(false), Map.of("GHOST", "x")))
                .isInstanceOf(UnknownBiosAttributeException.class);
        assertThatThrownBy(() -> coercer.coerceIfAny(menu(false), Map.of("E1", "Disable")))
                .isInstanceOf(InvalidBiosValueException.class);
        assertThatThrownBy(() -> coercer.coerceIfAny(menu(false), blankKey))
                .isInstanceOf(InvalidBiosValueException.class);
    }
}
