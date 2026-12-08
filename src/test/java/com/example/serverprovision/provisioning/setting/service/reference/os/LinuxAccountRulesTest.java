package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
import com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 교차 검증 CV-5 · CV-6 — 리눅스 계정 규칙: 이름 중복 · root 금지, 로그인할 수 있는 계정만 접근 수단으로 센다. */
class LinuxAccountRulesTest {

    private static UserRequest user(String name, String password, boolean sudo, boolean keep) {
        return new UserRequest(name, password, null, sudo, null, keep);
    }

    @Test
    @DisplayName("이름 규칙 — 같은 이름 두 번 · root 는 400 field=users, 겹치지 않으면 통과, 목록이 없어도 통과")
    void usernames() {
        assertThatThrownBy(() -> LinuxAccountRules.validateUsers(List.of(user("ops", "pw-1", true, false), user("ops", null, false, false))))
                .isInstanceOf(InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "users")
                .hasMessageContaining("ops");
        assertThatThrownBy(() -> LinuxAccountRules.validateUsers(List.of(user("root", "pw-1", true, false))))
                .isInstanceOf(InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "users");
        assertThatCode(() -> LinuxAccountRules.validateUsers(List.of(user("ops", "pw-1", true, false), user("dev", null, false, false))))
                .doesNotThrowAnyException();
        assertThatCode(() -> LinuxAccountRules.validateUsers(null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("접근 수단 — 비밀번호 없는 계정은 세지 않고, 값이 있거나 기존 값을 이어받는(유지) 계정은 센다")
    void loginUsers() {
        assertThat(LinuxAccountRules.anyLoginUser(List.of(user("ops", null, true, false)))).isFalse();
        assertThat(LinuxAccountRules.anyLoginUser(List.of(user("ops", "pw-1", false, false)))).isTrue();
        assertThat(LinuxAccountRules.anyLoginUser(List.of(user("ops", null, false, true)))).isTrue();
        assertThat(LinuxAccountRules.anyLoginUser(null)).isFalse();
    }

    @Test
    @DisplayName("Ubuntu 접근 수단 — 로그인할 수 있고 sudo 인 사용자만 센다")
    void loginSudoers() {
        assertThat(LinuxAccountRules.anyLoginSudoer(List.of(user("ops", "pw-1", false, false)))).isFalse();
        assertThat(LinuxAccountRules.anyLoginSudoer(List.of(user("ops", null, true, false)))).isFalse();
        assertThat(LinuxAccountRules.anyLoginSudoer(List.of(user("dev", "pw-1", false, false), user("ops", "pw-2", true, false)))).isTrue();
        assertThat(LinuxAccountRules.anyLoginSudoer(List.of(user("ops", null, true, true)))).isTrue();
    }
}
