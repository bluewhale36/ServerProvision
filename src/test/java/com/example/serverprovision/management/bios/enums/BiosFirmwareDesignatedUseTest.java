package com.example.serverprovision.management.bios.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class BiosFirmwareDesignatedUseTest {

    @Test
    @DisplayName("승인 취소 문장은 단계 이름을 작은따옴표로 감싸지 않는다. iPhone 에서 여는 따옴표 바로 뒤에서 줄이 바뀌었다(HF69)")
    void revokeWarningsHaveNoQuotedStepName() {
        Arrays.stream(BiosFirmwareDesignatedUse.values())
                .flatMap(use -> use.revokeWarning().stream())
                .forEach(warning -> assertThat(warning).doesNotContain("'").contains("BIOS 설정 단계가 있으면"));
    }

    @Test
    @DisplayName("쓰이지 않는 펌웨어에는 승인 취소 문장이 없다")
    void noneHasNoWarning() {
        assertThat(BiosFirmwareDesignatedUse.NONE.revokeWarning()).isEmpty();
    }
}
