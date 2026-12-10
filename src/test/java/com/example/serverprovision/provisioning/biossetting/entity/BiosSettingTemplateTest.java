package com.example.serverprovision.provisioning.biossetting.entity;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 템플릿의 기준 펌웨어와 호환 펌웨어가 지키는 불변식. */
class BiosSettingTemplateTest {

    private final BoardModel board = board(2L, "MS74-HB0");
    private final BoardBIOS f33 = approvedFirmware(31L, board, "F33");
    private final BoardBIOS f32 = approvedFirmware(32L, board, "F32");
    private final BoardBIOS f31 = approvedFirmware(33L, board, "F31");

    private static BiosSettingValues values(String value) {
        return new BiosSettingValues(Map.of(BiosAttributeName.of("Whitley0000"), BiosAttributeValue.ofString(value)));
    }

    private BiosSettingTemplate template() {
        return BiosSettingTemplate.builder().name("표준").description("설명").baseBios(f33).values(values("Disable")).build();
    }

    @Test
    @DisplayName("작성: 메인보드는 기준 펌웨어의 메인보드로 정해지고 호환 펌웨어는 비어 있다")
    void boardComesFromBaseFirmware() {
        BiosSettingTemplate template = template();

        assertThat(template.getBoardModel()).isSameAs(board);
        assertThat(template.getBaseBios()).isSameAs(f33);
        assertThat(template.isBase(f33)).isTrue();
        assertThat(template.isBase(f32)).isFalse();
        assertThat(template.getCompatibleFirmwares()).isEmpty();
    }

    @Test
    @DisplayName("작성: 기준 펌웨어 없이는 만들 수 없다")
    void baseFirmwareIsRequired() {
        assertThatThrownBy(() -> BiosSettingTemplate.builder().name("표준").values(values("Disable")).build())
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("수정: 값과 호환 목록을 통째로 바꾼다. 남는 펌웨어는 그대로 두고 빠진 것만 지우고 새것만 더한다")
    void updateReplacesCompatibleSet() {
        BiosSettingTemplate template = template();
        template.update("표준", "설명", values("Disable"), List.of(f32, f31));

        template.update("표준 v2", "개정", values("Enable"), List.of(f31));

        assertThat(template.getName()).isEqualTo("표준 v2");
        assertThat(template.getValues().entries().get(BiosAttributeName.of("Whitley0000")).jsonValue()).isEqualTo("Enable");
        assertThat(template.getCompatibleFirmwares()).containsExactly(f31);
        assertThat(template.isCompatible(f31)).isTrue();
        assertThat(template.isCompatible(f32)).isFalse();
        assertThat(template.getBaseBios()).isSameAs(f33);
    }

    @Test
    @DisplayName("수정: 호환 목록만 바뀌어도 수정 시각을 건드린다. 조인 표만 바뀌면 템플릿 행이 갱신되지 않기 때문이다")
    void touchesWhenOnlyCompatibleListChanges() {
        BiosSettingTemplate template = template();

        template.update("표준", "설명", values("Disable"), List.of());
        assertThat(template.getUpdatedAt()).as("목록이 그대로면 건드리지 않는다").isNull();

        template.update("표준", "설명", values("Disable"), List.of(f32));
        assertThat(template.getUpdatedAt()).as("추가").isNotNull();
    }

    @Test
    @DisplayName("수정: 같은 펌웨어를 두 번 받아도 한 번만 든다")
    void updateIgnoresDuplicates() {
        BiosSettingTemplate template = template();

        template.update("표준", "설명", values("Disable"), List.of(f32, f32));

        assertThat(template.getCompatibleFirmwares()).containsExactly(f32);
    }

    @Test
    @DisplayName("수정: 기준 펌웨어는 호환 펌웨어로 둘 수 없다")
    void baseCannotBeCompatible() {
        BiosSettingTemplate template = template();

        assertThatThrownBy(() -> template.update("표준", "설명", values("Disable"), List.of(f33)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("기준 펌웨어는 호환 펌웨어로 둘 수 없습니다.");
        assertThat(template.getCompatibleFirmwares()).isEmpty();
    }

    @Test
    @DisplayName("수정: 다른 메인보드의 펌웨어는 호환 펌웨어로 둘 수 없다")
    void firmwareOfOtherBoardCannotBeCompatible() {
        BiosSettingTemplate template = template();
        BoardBIOS other = approvedFirmware(41L, board(3L, "MS04-CE0"), "F31");

        assertThatThrownBy(() -> template.update("표준", "설명", values("Disable"), List.of(other)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("다른 메인보드의 펌웨어는 호환 펌웨어로 둘 수 없습니다.");
    }

    @Test
    @DisplayName("호환 펌웨어의 보기는 바꿀 수 없다. 바꾸는 길은 update 하나다")
    void compatibleViewIsReadOnly() {
        BiosSettingTemplate template = template();

        assertThatThrownBy(() -> template.getCompatibleFirmwares().add(f32))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("호환 하나 더하기: 이름, 값, 다른 호환 펌웨어는 그대로다. 이미 호환이면 아무것도 바꾸지 않는다")
    void addCompatibleKeepsTheRest() {
        BiosSettingTemplate template = template();
        template.update("표준", "설명", values("Disable"), List.of(f32));

        assertThat(template.addCompatible(f31)).isTrue();
        assertThat(template.addCompatible(f31)).isFalse();

        assertThat(template.getCompatibleFirmwares()).containsExactly(f32, f31);
        assertThat(template.getName()).isEqualTo("표준");
        assertThat(template.getValues().entries().get(BiosAttributeName.of("Whitley0000")).jsonValue()).isEqualTo("Disable");
    }

    @Test
    @DisplayName("호환 하나 더하기: 기준 펌웨어와 다른 메인보드의 펌웨어는 받지 않는다")
    void addCompatibleRejectsBaseAndOtherBoard() {
        BiosSettingTemplate template = template();
        BoardBIOS otherBoard = approvedFirmware(99L, com.example.serverprovision.support.BiosMaterialFixtures.board(77L, "MS73-HB1"), "F47");

        assertThatThrownBy(() -> template.addCompatible(f33)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> template.addCompatible(otherBoard)).isInstanceOf(IllegalArgumentException.class);
        assertThat(template.getCompatibleFirmwares()).isEmpty();
    }
}
