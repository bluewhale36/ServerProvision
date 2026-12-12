package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosTemplateFixtures.template;
import static com.example.serverprovision.support.BiosTemplateFixtures.values;
import static org.assertj.core.api.Assertions.assertThat;

/** 한 메인보드의 템플릿 가운데 목표 BIOS 펌웨어를 선언한 하나를 고르는 규칙(U10 Q5). */
class TemplateChoiceTest {

    private final BoardModel ms74 = board(6L, "MS74-HB0");
    private final BoardBIOS f31 = approvedFirmware(31L, ms74, "F31");
    private final BoardBIOS f32 = approvedFirmware(32L, ms74, "F32");
    private final BoardBIOS f33 = approvedFirmware(33L, ms74, "F33");
    private final BiosSettingTemplate forF32 = template(1L, "MS74 F32", f32, values("TER012", "ANSI"), f31);
    private final BiosSettingTemplate forF33 = template(2L, "MS74 F33", f33, values("TER012", "VT100"));

    @Test
    @DisplayName("기준이나 호환으로 둔 템플릿 하나를 고른다. F31 은 호환이라 F32 용 템플릿이 쓰인다")
    void picksDeclaringTemplate() {
        assertThat(TemplateChoice.among(List.of(forF32, forF33), 33L).single()).contains(forF33);
        assertThat(TemplateChoice.among(List.of(forF32, forF33), 31L).single()).contains(forF32);
        assertThat(forF32.declaredFirmwareIds()).containsExactly(32L, 31L);
    }

    @Test
    @DisplayName("선언한 템플릿이 없으면 none, 둘이 함께 선언하면 ambiguous 와 두 이름이 든 사유")
    void noneAndAmbiguous() {
        BoardBIOS f34 = approvedFirmware(34L, ms74, "F34");
        assertThat(TemplateChoice.among(List.of(forF32, forF33), f34.getId()).none()).isTrue();

        BiosSettingTemplate overlapping = template(3L, "MS74 F32+F33", f32, values("TER012", "VT100"), f33);
        TemplateChoice choice = TemplateChoice.among(List.of(overlapping, forF33), 33L);
        assertThat(choice.ambiguous()).isTrue();
        assertThat(choice.single()).isEmpty();
        assertThat(choice.ambiguityReason("F33"))
                .isEqualTo("템플릿 'MS74 F32+F33' 와 'MS74 F33' 가 구울 BIOS 펌웨어(F33)를 함께 선언해 적용할 템플릿을 정할 수 없습니다.");
    }
}
