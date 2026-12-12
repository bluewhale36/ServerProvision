package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 선택되지 않은 쪽의 한 줄 문장. 판정한 쪽이 문장을 지어 넘기면 그것을, 아니면 사유의 고정 문구를 쓴다. */
class AxisResolutionTest {

    private static final String SENTENCE =
            "BIOS 세팅 템플릿(표준 BIOS)이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";

    @Test
    @DisplayName("문장을 지어 넘기면 화면의 한 줄이 그 문장이 되고, 등급은 사유가 정한다")
    void explanationReplacesFixedMessage() {
        AxisResolution blocked = AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED, SENTENCE);

        assertThat(blocked.message("BIOS")).isEqualTo("BIOS: " + SENTENCE);
        assertThat(blocked.isBlocked()).isTrue();
        assertThat(blocked.isSelected()).isFalse();
        assertThat(blocked.reason()).isEqualTo(FirmwareAxisReason.BIOS_SETTING_BLOCKED);
    }

    @Test
    @DisplayName("문장을 넘기지 않으면 사유의 고정 문구를 쓴다")
    void fixedMessageWithoutExplanation() {
        assertThat(AxisResolution.of(FirmwareAxisReason.FILE_MISSING).message("BIOS"))
                .isEqualTo("BIOS: 펌웨어 파일을 찾을 수 없어 건너뜁니다");
        assertThat(AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED).message("BIOS"))
                .isEqualTo("BIOS: BIOS 설정을 적용할 BIOS 펌웨어를 구울 수 없습니다");
    }

    @Test
    @DisplayName("해석 결과의 등급과 게스트 콘솔 요약은 문장과 무관하게 사유로 정해진다")
    void gradeAndWireSummaryFollowReason() {
        FirmwareResolution resolution = new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED, SENTENCE),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc/image.ima_enc"));

        assertThat(resolution.grade()).isEqualTo(ReadinessGrade.BLOCKED);
        assertThat(resolution.notes()).containsExactly("BIOS: " + SENTENCE);
        assertThat(resolution.wireSummary()).isEqualTo("BIOS=BIOS_SETTING_BLOCKED BMC=13.06.27");
    }
}
