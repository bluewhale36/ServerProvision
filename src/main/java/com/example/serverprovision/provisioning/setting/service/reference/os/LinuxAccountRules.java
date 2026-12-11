package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
import com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 리눅스 설치의 계정 규칙 — RHEL · Debian 계열 검사기가 공유하는 값 검증(의존성 0 static, {@link LinuxPartitionRules} 와 같은 자리).
 * 사용자 이름은 겹치지 않고 root 가 아니어야 하며, 접근 수단으로는 로그인할 수 있는 계정(비밀번호가 있거나 이어받는 계정)만 센다.
 */
public final class LinuxAccountRules {

    /** 설치 프로그램이 따로 다루는 계정 — 일반 사용자 목록에 두면 useradd 가 실패한다. */
    private static final String ROOT = "root";

    private LinuxAccountRules() {
    }

    /** 사용자 이름 규칙 — root 금지와 중복 금지. 목록이 없으면 통과. */
    public static void validateUsers(List<UserRequest> users) {
        Set<String> seen = new HashSet<>();
        for (UserRequest user : usersOf(users)) {
            if (ROOT.equals(user.getUsername())) {
                throw InvalidUserAccessException.reservedUsername(ROOT);
            }
            if (!seen.add(user.getUsername())) {
                throw InvalidUserAccessException.duplicateUsername(user.getUsername());
            }
        }
    }

    /** 로그인할 수 있는 일반 사용자가 있는가(RHEL 접근 규칙). */
    public static boolean anyLoginUser(List<UserRequest> users) {
        return usersOf(users).stream().anyMatch(UserRequest::providesPassword);
    }

    /** 로그인할 수 있고 sudo 권한이 있는 일반 사용자가 있는가(root 가 잠기는 Ubuntu 의 접근 규칙). */
    public static boolean anyLoginSudoer(List<UserRequest> users) {
        return usersOf(users).stream().anyMatch(u -> u.providesPassword() && u.isGrantedSudo());
    }

    private static List<UserRequest> usersOf(List<UserRequest> users) {
        return users == null ? List.of() : users.stream().filter(Objects::nonNull).toList();
    }
}
