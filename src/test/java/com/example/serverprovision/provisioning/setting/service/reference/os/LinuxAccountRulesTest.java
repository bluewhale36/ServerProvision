package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
import com.example.serverprovision.provisioning.setting.enums.OSFamily;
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
        assertThatThrownBy(() -> LinuxAccountRules.validateUsers(List.of(user("ops", "pw-1", true, false), user("ops", null, false, false)), OSFamily.RHEL_BASED))
                .isInstanceOf(InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "users")
                .hasMessageContaining("ops");
        assertThatThrownBy(() -> LinuxAccountRules.validateUsers(List.of(user("root", "pw-1", true, false)), OSFamily.RHEL_BASED))
                .isInstanceOf(InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "users");
        assertThatCode(() -> LinuxAccountRules.validateUsers(List.of(user("ops", "pw-1", true, false), user("dev", "pw-2", false, false)), OSFamily.RHEL_BASED))
                .doesNotThrowAnyException();
        assertThatCode(() -> LinuxAccountRules.validateUsers(null, OSFamily.DEBIAN_BASED)).doesNotThrowAnyException();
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

    @Test
    @DisplayName("HF54 비밀번호 필수 — 값이 없는 사용자는 계열과 무관하게 400, 수정 저장의 유지 표시는 통과")
    void passwordRequired() {
        for (OSFamily family : List.of(OSFamily.RHEL_BASED, OSFamily.DEBIAN_BASED)) {
            assertThatThrownBy(() -> LinuxAccountRules.validateUsers(List.of(user("ops", "pw-1", true, false), user("dev", null, false, false)), family))
                    .isInstanceOf(InvalidUserAccessException.class)
                    .hasFieldOrPropertyWithValue("fieldName", "users")
                    .hasMessage("사용자(dev)의 비밀번호를 입력해야 합니다.");
        }
        assertThatCode(() -> LinuxAccountRules.validateUsers(List.of(user("ops", null, true, true)), OSFamily.DEBIAN_BASED))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HF54 첫 사용자 sudo — Debian 계열은 첫 사용자의 sudo 가 꺼지면 400, 둘째 이후와 RHEL 계열은 통과")
    void firstUserSudo() {
        assertThatThrownBy(() -> LinuxAccountRules.validateUsers(List.of(user("dev", "pw-1", false, false), user("ops", "pw-2", true, false)), OSFamily.DEBIAN_BASED))
                .isInstanceOf(InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "users")
                .hasMessage("Ubuntu 설치의 첫 사용자(dev)는 sudo 권한이 있어야 합니다.");
        assertThatCode(() -> LinuxAccountRules.validateUsers(List.of(user("ops", "pw-1", true, false), user("dev", "pw-2", false, false)), OSFamily.DEBIAN_BASED))
                .doesNotThrowAnyException();
        assertThatCode(() -> LinuxAccountRules.validateUsers(List.of(user("dev", "pw-1", false, false)), OSFamily.RHEL_BASED))
                .doesNotThrowAnyException();
        assertThat(OSFamily.firstUserSudoFixedNames()).containsExactly("DEBIAN_BASED");
    }

    @Test
    @DisplayName("HF54 저장본 술어 — 유지 표시만 있고 값이 없는 사용자는 저장본에서 '비밀번호 없음' 이다(요청 술어와 다르다)")
    void storedPassword() {
        List<UserRequest> legacy = List.of(user("ops", "pw-1", true, false), user("dev", null, false, true));
        assertThat(LinuxAccountRules.firstWithoutStoredPassword(legacy)).map(UserRequest::getUsername).contains("dev");
        assertThat(LinuxAccountRules.firstWithoutPassword(legacy)).isEmpty();
    }
}
