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


    @Test
    @DisplayName("HF48-3 원인 문장: 판정한 쪽이 지은 문장이 있으면 그것, 없으면 사유의 원인 문장이다. 결과는 말하지 않고 마침표로 끝난다")
    void causeSentence() {
        assertThat(AxisResolution.of(FirmwareAxisReason.MARKER_MISSING).cause())
                .isEqualTo("펌웨어 파일의 무결성 표식이 없습니다.");
        assertThat(AxisResolution.of(FirmwareAxisReason.NOT_APPROVED).cause())
                .isEqualTo("정의서가 지정한 펌웨어가 승인되지 않았습니다.");
        assertThat(AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED, "템플릿이 이 펌웨어와 맞지 않습니다").cause())
                .isEqualTo("템플릿이 이 펌웨어와 맞지 않습니다.");
        assertThat(AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED, "이미 마침표가 있습니다.").cause())
                .isEqualTo("이미 마침표가 있습니다.");
    }

    @Test
    @DisplayName("HF48-3 막힌 펌웨어의 원인을 잇는다. 건너뛰는 펌웨어와 굽기로 정해진 펌웨어는 들지 않는다")
    void blockedCauses() {
        FirmwareResolution bmcBlocked = new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.DISABLED), AxisResolution.of(FirmwareAxisReason.MARKER_MISSING));
        FirmwareResolution biosUnapproved = new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.NOT_APPROVED), AxisResolution.selected(2L, "13.06.27", "/fw/bmc"));
        FirmwareResolution bothBlocked = new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.SIGNATURE_INVALID), AxisResolution.of(FirmwareAxisReason.MARKER_MISSING));
        FirmwareResolution ready = new FirmwareResolution(
                AxisResolution.selected(1L, "F29", "/fw/bios"), AxisResolution.selected(2L, "13.06.27", "/fw/bmc"));

        assertThat(bmcBlocked.blockedCauses()).isEqualTo("BMC: 펌웨어 파일의 무결성 표식이 없습니다.");
        assertThat(bothBlocked.blockedCauses())
                .isEqualTo("BIOS: 펌웨어 파일이 변조됐거나 손상됐습니다. BMC: 펌웨어 파일의 무결성 표식이 없습니다.");
        assertThat(ready.blockedCauses()).isEmpty();
        // HF67 지정한 펌웨어의 승인이 없으면 건너뛰지 않고 자원 대기에 든다. 개시는 막지 않는다.
        assertThat(biosUnapproved.grade()).isEqualTo(com.example.serverprovision.execution.engine.phase.ReadinessGrade.BLOCKED);
        assertThat(biosUnapproved.blockedCauses()).isEqualTo("BIOS: 정의서가 지정한 펌웨어가 승인되지 않았습니다.");
        assertThat(biosUnapproved.startBlocks()).isEmpty();
    }

    @Test
    @DisplayName("HF48-3 판정한 쪽이 지은 문장에는 펌웨어 이름을 앞에 붙이지 않는다. 사유의 원인 문장에만 붙인다")
    void labeledCause() {
        assertThat(AxisResolution.of(FirmwareAxisReason.MARKER_MISSING).labeledCause("BMC"))
                .isEqualTo("BMC: 펌웨어 파일의 무결성 표식이 없습니다.");
        assertThat(AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED,
                "BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 펌웨어 파일의 무결성 표식이 없습니다.").labeledCause("BIOS"))
                .isEqualTo("BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 펌웨어 파일의 무결성 표식이 없습니다.");
        assertThat(AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED,
                "할당된 BIOS 설정 값이 구울 BIOS 펌웨어(F29)와 맞지 않습니다: Boot Mode").labeledCause("BIOS"))
                .isEqualTo("할당된 BIOS 설정 값이 구울 BIOS 펌웨어(F29)와 맞지 않습니다: Boot Mode.");
    }

    @Test
    @DisplayName("HF48-3 실패로 닫는 줄의 사유: 사유의 고정 문장에는 펌웨어 이름을 붙이고, 판정이 지은 문장은 그대로 쓴다. 둘 다 마침표로 끝난다")
    void failureSentence() {
        assertThat(AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED).failureSentence("BIOS"))
                .isEqualTo("BIOS: BIOS 설정을 적용할 BIOS 펌웨어를 구울 수 없습니다.");
        assertThat(AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED,
                "할당된 BIOS 설정 값이 구울 BIOS 펌웨어(F29)와 맞지 않습니다: Boot Mode").failureSentence("BIOS"))
                .isEqualTo("할당된 BIOS 설정 값이 구울 BIOS 펌웨어(F29)와 맞지 않습니다: Boot Mode.");
    }
}
