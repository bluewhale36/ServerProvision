package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.biossetting.enums.BiosVersionViolation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** S23-2-1 — 관리자 입력은 허용 문자까지 보고, BMC 보고값은 비어 있지 않음과 길이만 본다. */
class BiosVersionTest {

    @ParameterizedTest
    @ValueSource(strings = {"F44", "S23-2-1", "1.0.3", "R01_a"})
    @DisplayName("관리자 입력: 영문 · 숫자 · 점 · 밑줄 · 하이픈은 통과")
    void inputAllowed(String raw) {
        assertThat(BiosVersion.violationOf(raw)).isEmpty();
        assertThat(BiosVersion.parseInput(" " + raw + " ").value()).isEqualTo(raw);
    }

    @Test
    @DisplayName("관리자 입력: 비어 있음 · 허용 문자 밖 · 64 자 초과는 위반 종류와 문구로")
    void inputViolations() {
        assertThat(BiosVersion.violationOf(" ")).contains(BiosVersionViolation.BLANK);
        assertThat(BiosVersion.violationOf("F 4")).contains(BiosVersionViolation.NOT_ALLOWED);
        assertThat(BiosVersion.violationOf("버전")).contains(BiosVersionViolation.NOT_ALLOWED);
        assertThat(BiosVersion.violationOf("F".repeat(65))).contains(BiosVersionViolation.NOT_ALLOWED);
        assertThatThrownBy(() -> BiosVersion.parseInput("F 4"))
                .hasMessage("BIOS 버전은 영문, 숫자, 점, 밑줄, 하이픈으로 64 자까지 입력해야 합니다.");
    }

    @Test
    @DisplayName("BMC 보고값: 공백 · 괄호가 있어도 받는다(생성자) · 비면 거절 · 번들 문자열과 대조")
    void reportedValues() {
        assertThat(BiosVersion.of("R01 (2024)").value()).isEqualTo("R01 (2024)");
        assertThatThrownBy(() -> BiosVersion.of(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(BiosVersion.of("F44").matches(" F44 ")).isTrue();
        assertThat(BiosVersion.of("F44").matches("F45")).isFalse();
        assertThat(BiosVersion.of("F44").matches(null)).isFalse();
    }
}
