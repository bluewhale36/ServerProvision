package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 리눅스 설치의 계정 규칙. RHEL · Debian 계열 검사기와 설치 해석이 함께 쓰는 값 검증이다(의존성 0 static, {@link LinuxPartitionRules} 와 같은 자리).
 * 사용자 이름은 겹치지 않고 root 가 아니어야 한다. 모든 사용자는 비밀번호가 있어야 하고, 첫 사용자가 늘 sudo 를 받는 계열은 첫 사용자의 sudo 를 켜야 한다(HF54).
 */
public final class LinuxAccountRules {

    /** 설치 프로그램이 따로 다루는 계정 — 일반 사용자 목록에 두면 useradd 가 실패한다. */
    private static final String ROOT = "root";

    private LinuxAccountRules() {
    }

    /** 사용자 목록 규칙. 이름(root 금지, 중복 금지), 비밀번호 필수, 계열의 첫 사용자 sudo 순으로 보고 첫 위반을 400 으로 던진다. */
    public static void validateUsers(List<UserRequest> users, OSFamily family) {
        Set<String> seen = new HashSet<>();
        for (UserRequest user : usersOf(users)) {
            if (ROOT.equals(user.getUsername())) {
                throw InvalidUserAccessException.reservedUsername(ROOT);
            }
            if (!seen.add(user.getUsername())) {
                throw InvalidUserAccessException.duplicateUsername(user.getUsername());
            }
        }
        firstWithoutPassword(users).ifPresent(user -> {
            throw InvalidUserAccessException.passwordRequired(user.getUsername());
        });
        firstUserLackingSudo(users, family).ifPresent(user -> {
            throw InvalidUserAccessException.firstUserSudoRequired(user.getUsername());
        });
    }

    /** 비밀번호를 싣지도 이어받지도 않는 첫 사용자. 수정 저장의 유지 표시는 값을 이어받으므로 통과한다. */
    public static Optional<UserRequest> firstWithoutPassword(List<UserRequest> users) {
        return usersOf(users).stream().filter(user -> !user.providesPassword()).findFirst();
    }

    /**
     * 저장본 · 할당 스냅숏에서 비밀번호 값이 없는 첫 사용자. 유지 표시는 요청 단계에서만 뜻이 있어 여기서는 세지 않는다. HF12 전 수정 저장은
     * 유지 표시만 남기고 값을 비운 채 저장했으므로, 요청 술어로 저장본을 보면 그런 사용자를 '비밀번호 있음' 으로 잘못 본다(HF54 검토).
     */
    public static Optional<UserRequest> firstWithoutStoredPassword(List<UserRequest> users) {
        return usersOf(users).stream().filter(user -> !user.hasPassword()).findFirst();
    }

    /** 첫 사용자가 늘 sudo 를 받는 계열인데 첫 사용자의 sudo 가 꺼져 있으면 그 사용자. */
    public static Optional<UserRequest> firstUserLackingSudo(List<UserRequest> users, OSFamily family) {
        if (!family.isFirstUserSudoFixed()) {
            return Optional.empty();
        }
        return usersOf(users).stream().findFirst().filter(user -> !user.isGrantedSudo());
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
