package com.example.serverprovision.provisioning.setting.dto.request;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** E4-1-c-2 — Ubuntu 설치 계약의 OpenSSH 두 항목과 호스트명 검증(HF33 F-2). */
class UbuntuInstallationRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("OpenSSH 두 항목은 값이 없으면 켬, 비밀번호 로그인은 서버를 설치할 때만 열린다")
    void sshDefaultsAndPasswordLogin() {
        assertThat(ubuntu("node-01", null, null).sshPasswordLoginOpen()).isTrue();
        assertThat(ubuntu("node-01", true, false).sshPasswordLoginOpen()).isFalse();
        UbuntuInstallationRequest noServer = ubuntu("node-01", false, true);
        assertThat(noServer.isAllowSshPassword()).isTrue();   // 막힌 상자의 값은 그대로 둔다
        assertThat(noServer.sshPasswordLoginOpen()).isFalse();
    }

    @Test
    @DisplayName("빈 호스트명은 '호스트명은 필수 값입니다.' 한 줄만 낸다(HF33 F-2)")
    void blankHostname_oneViolation() {
        for (String blank : new String[]{"", "   "}) {
            Set<ConstraintViolation<UbuntuInstallationRequest>> violations = validator.validateProperty(ubuntu(blank, null, null), "hostname");
            assertThat(violations).extracting(ConstraintViolation::getMessage).containsExactly("호스트명은 필수 값입니다.");
        }
    }

    @Test
    @DisplayName("형식이 틀린 호스트명은 형식 문장 한 줄만 낸다")
    void invalidHostname_onePatternViolation() {
        assertThat(validator.validateProperty(ubuntu("Node_01", null, null), "hostname")).extracting(ConstraintViolation::getMessage)
                .containsExactly("호스트명은 소문자, 숫자, 하이픈, 마침표만 쓸 수 있습니다.");
        assertThat(validator.validateProperty(ubuntu("node-01.lab", null, null), "hostname")).isEmpty();
    }

    @Test
    @DisplayName("비밀번호를 바꿔 끼운 사본도 OpenSSH 두 항목을 그대로 가진다")
    void withPatchedPasswords_keepsSsh() {
        UbuntuInstallationRequest copy = (UbuntuInstallationRequest) ubuntu("node-01", false, false).withoutSecrets();
        assertThat(copy.isInstallSshServer()).isFalse();
        assertThat(copy.isAllowSshPassword()).isFalse();
    }

    private static UbuntuInstallationRequest ubuntu(String hostname, Boolean installSshServer, Boolean allowSshPassword) {
        return new UbuntuInstallationRequest(1L, 10L, null, List.of(), List.of(), hostname, installSshServer, allowSshPassword);
    }
}
