package com.example.serverprovision.provisioning.setting.exception;

import com.example.serverprovision.global.exception.FieldBoundBadRequestException;

/**
 * 리눅스 설치의 계정 규칙 위반 (400, field-bound) — 설치 후 접근 가능성(legacy NO_ACCESSIBLE_USER 이관)과 사용자 목록의 이름 규칙.
 * 규칙 SSOT 는 {@code LinuxAccountRules} 이고, 폼은 이 400 의 필드 오류를 해당 칸 옆에 그린다.
 */
public class InvalidUserAccessException extends FieldBoundBadRequestException {

    /** 비밀번호 없는 사용자(HF54). 폼의 제출 전 검사도 이 틀로 같은 문장을 그린다. {0} = 사용자 이름. */
    public static final String PASSWORD_REQUIRED_PATTERN = "사용자({0})의 비밀번호를 입력해야 합니다.";

    /** sudo 아닌 첫 사용자(HF54). 폼은 첫 줄 sudo 칸을 잠가 먼저 막으므로 직접 요청에서만 난다. {0} = 사용자 이름. */
    public static final String FIRST_USER_SUDO_PATTERN = "Ubuntu 설치의 첫 사용자({0})는 sudo 권한이 있어야 합니다.";

    private InvalidUserAccessException(String message, String fieldName) {
        super(message, fieldName);
    }

    /** 사용자 비밀번호는 모든 계열에서 필수다(2026-12-20 사용자 결정). */
    public static InvalidUserAccessException passwordRequired(String username) {
        return new InvalidUserAccessException(PASSWORD_REQUIRED_PATTERN.replace("{0}", username), "users");
    }

    /** 첫 사용자가 늘 sudo 를 받는 계열에서 첫 사용자의 sudo 를 끈 요청. */
    public static InvalidUserAccessException firstUserSudoRequired(String username) {
        return new InvalidUserAccessException(FIRST_USER_SUDO_PATTERN.replace("{0}", username), "users");
    }

    /** RHEL — 비밀번호가 있는 root 도 비밀번호가 있는 일반 사용자도 없으면 설치 후 접근 불가. */
    public static InvalidUserAccessException rhelNoAccessibleUser() {
        return new InvalidUserAccessException(
                "비밀번호가 있는 root 또는 비밀번호가 있는 일반 사용자가 하나 이상 있어야 합니다. "
                        + "비밀번호가 없는 계정은 잠긴 채 설치되어 설치 후 시스템에 접근할 수 없습니다.", "rootPassword");
    }

    /** Ubuntu — root 가 잠긴 채 설치되므로 비밀번호가 있는 sudo 사용자가 관리 접근의 유일한 길이다. */
    public static InvalidUserAccessException ubuntuUserRequired() {
        return new InvalidUserAccessException(
                "Ubuntu 설치는 비밀번호와 sudo 권한이 있는 일반 사용자를 1명 이상 등록해야 합니다 "
                        + "(root 는 잠금 상태로 설치되며 접속 후 sudo 로 엽니다).", "users");
    }

    /** 같은 사용자 이름이 두 번 있다 — 설치 프로그램이 두 번째 계정을 만들다 멈춘다. */
    public static InvalidUserAccessException duplicateUsername(String username) {
        return new InvalidUserAccessException(
                "사용자 이름(" + username + ")이 두 번 있습니다. 사용자 이름은 겹치지 않아야 합니다.", "users");
    }

    /** root 는 설치 프로그램이 이미 만드는 계정이라 일반 사용자 이름으로 쓸 수 없다. */
    public static InvalidUserAccessException reservedUsername(String username) {
        return new InvalidUserAccessException(
                username + " 는 일반 사용자 이름으로 쓸 수 없습니다.", "users");
    }
}
