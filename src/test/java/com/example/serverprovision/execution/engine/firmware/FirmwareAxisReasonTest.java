package com.example.serverprovision.execution.engine.firmware;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 굽지 못하는 사유가 드는 원인 문장. 개시 차단 사유가 "BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다." 뒤에 이 문장을 잇는다.
 * 집행 화면의 문장은 '건너뜁니다' 로 끝나 개시를 막는 자리에 쓸 수 없어서 원인만 말하는 문장을 따로 든다.
 */
class FirmwareAxisReasonTest {

    @Test
    @DisplayName("사유마다 원인 문장이 하나씩 있다")
    void causeSentences() {
        Map<FirmwareAxisReason, String> causes = Arrays.stream(FirmwareAxisReason.values())
                .collect(Collectors.toMap(Function.identity(), FirmwareAxisReason::getCause));

        assertThat(causes).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(Map.entry(
                FirmwareAxisReason.CONTENT_CHANGED, "펌웨어 파일의 내용이 등록한 때와 달라 자원 무결성 점검에서 내용 변경을 해결해야 합니다."),
                Map.entry(FirmwareAxisReason.NO_CANDIDATE, "이 메인보드에 승인되고 활성인 펌웨어가 없습니다."),
                Map.entry(FirmwareAxisReason.REFERENCE_GONE, "정의서가 지정한 펌웨어가 삭제되었습니다."),
                Map.entry(FirmwareAxisReason.DISABLED, "정의서가 지정한 펌웨어가 비활성 상태입니다."),
                Map.entry(FirmwareAxisReason.NOT_APPROVED, "정의서가 지정한 펌웨어가 승인되지 않았습니다."),
                Map.entry(FirmwareAxisReason.FILE_MISSING, "펌웨어 파일을 찾을 수 없습니다."),
                Map.entry(FirmwareAxisReason.MARKER_MISSING, "펌웨어 파일의 무결성 표식이 없습니다."),
                Map.entry(FirmwareAxisReason.SIGNATURE_INVALID, "펌웨어 파일이 변조됐거나 손상됐습니다."),
                Map.entry(FirmwareAxisReason.BOARD_MISMATCH, "정의서가 지정한 메인보드가 이 서버의 메인보드와 다릅니다."),
                Map.entry(FirmwareAxisReason.BIOS_SETTING_BLOCKED, "BIOS 설정을 적용할 BIOS 펌웨어를 구울 수 없습니다.")));
    }

    @Test
    @DisplayName("착수한 뒤 건너뛸 수 없는 사유는 BIOS 설정이 걸린 것 하나뿐이고, 그 사유의 등급은 차단이다")
    void onlyBiosSettingBlockIsUnskippableAfterStart() {
        assertThat(Arrays.stream(FirmwareAxisReason.values()).filter(reason -> !reason.skippableAfterStart()))
                .containsExactly(FirmwareAxisReason.BIOS_SETTING_BLOCKED);
        assertThat(FirmwareAxisReason.BIOS_SETTING_BLOCKED.getOutcome()).isEqualTo(AxisResolution.AxisOutcome.BLOCKED);
    }

    @Test
    @DisplayName("개시를 막는 사유는 내용 변경 하나뿐이고, 그 문장은 어느 펌웨어인지와 원인 문장을 이은 것이다(HF67)")
    void onlyContentChangedBlocksStart() {
        assertThat(Arrays.stream(FirmwareAxisReason.values()).filter(reason -> reason.startBlock("BIOS").isPresent()))
                .containsExactly(FirmwareAxisReason.CONTENT_CHANGED);
        assertThat(FirmwareAxisReason.CONTENT_CHANGED.startBlock("BMC"))
                .contains("BMC " + FirmwareAxisReason.CONTENT_CHANGED.getCause());
        assertThat(FirmwareAxisReason.CONTENT_CHANGED.getOutcome()).isEqualTo(AxisResolution.AxisOutcome.BLOCKED);
        assertThat(FirmwareAxisReason.CONTENT_CHANGED.getUserMessage()).endsWith("(내용 변경)");
    }

    @ParameterizedTest
    @EnumSource(FirmwareAxisReason.class)
    @DisplayName("원인 문장은 합니다체 한 문장이고, 건너뛴다는 말과 상수 이름을 담지 않는다")
    void causeIsOnePlainSentence(FirmwareAxisReason reason) {
        String cause = reason.getCause();

        assertThat(cause).endsWith("니다.").doesNotContain("건너뜁니다").doesNotContain(reason.name());
        assertThat(cause.chars().filter(c -> c == '.').count()).isEqualTo(1);
    }
}
