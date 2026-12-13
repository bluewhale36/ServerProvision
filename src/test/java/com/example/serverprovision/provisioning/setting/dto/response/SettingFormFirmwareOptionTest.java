package com.example.serverprovision.provisioning.setting.dto.response;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse.FirmwareOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosTemplateFixtures.template;
import static com.example.serverprovision.support.BiosTemplateFixtures.values;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 정의서 폼이 "고른 템플릿이 구울 BIOS 펌웨어를 기준이나 호환으로 두는가" 를 알리는 데 쓰는 두 값.
 * 폼은 판정 규칙을 다시 짜지 않고, 서버가 내려 준 굽기 목표의 id 가 템플릿의 펌웨어 목록에 있는지만 본다.
 */
class SettingFormFirmwareOptionTest {

    private final BoardModel board = board(6L, "MS73-HB1");
    private final BoardBIOS f46 = approvedFirmware(3L, board, "F46");
    private final BoardBIOS f47 = approvedFirmware(9L, board, "F47");

    @Test
    @DisplayName("템플릿 선택지는 기준 펌웨어를 맨 앞에, 호환 펌웨어를 그 뒤에 든다")
    void templateOption_listsBaseThenCompatible() {
        BiosSettingTemplate saved = template(1L, "표준 BIOS", f46, values("TER012", "VT100"), f47);

        BiosTemplateOptionResponse option = BiosTemplateOptionResponse.from(saved);

        assertThat(option.firmwareIds()).containsExactly(3L, 9L);
        assertThat(option.boardModelId()).isEqualTo(6L);
        assertThat(option.boardModelName()).isEqualTo("MS73-HB1");
        assertThat(option.name()).isEqualTo("표준 BIOS");
    }

    @Test
    @DisplayName("호환 펌웨어가 없는 템플릿은 기준 펌웨어 하나만 든다")
    void templateOption_baseOnly() {
        assertThat(BiosTemplateOptionResponse.from(template(1L, "표준 BIOS", f46, values("TER012", "VT100"))).firmwareIds())
                .containsExactly(3L);
    }

    @Test
    @DisplayName("메인보드 선택지의 굽기 목표는 BIOS 목록의 첫 항목이다. 쓸 펌웨어가 없으면 없다")
    void boardOption_flashTargetIsFirstBios() {
        List<FirmwareOption> ranked = List.of(
                new FirmwareOption(9L, "F47", false, null, null), new FirmwareOption(3L, "F46", false, null, null));

        assertThat(boardOption(ranked).biosFlashTargetId()).isEqualTo(9L);
        assertThat(boardOption(List.of()).biosFlashTargetId()).isNull();
    }

    private static SettingBoardOptionResponse boardOption(List<FirmwareOption> biosList) {
        return new SettingBoardOptionResponse(6L, "MS73-HB1", true, null, false, null, null, true, "지원", biosList, List.of());
    }
}
