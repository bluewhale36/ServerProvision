package com.example.serverprovision.global.security.springsecurity.authorization;

import com.example.serverprovision.global.security.springsecurity.domain.Role;

import java.util.Collection;
import java.util.Optional;
import java.util.function.Supplier;

/** 등급이 필요한 동작. 도메인의 동작 enum 이 최소 등급과 거절 문구만 주고, 등급 판정은 여기 한 곳에서 한다. */
public interface RoleGatedAction {

    Role minRole();

    String deniedMessage();

    /** 이 권한 집합으로 할 수 있는가. 권한은 펼쳐 저장하므로(상위 등급은 하위 행을 함께 가진다) 최소 등급이 들어 있는지만 본다. */
    default boolean allows(Collection<Role> roles) {
        return roles != null && roles.contains(minRole());
    }

    /** 등급이 모자라면 그 사유. 화면의 비활성 사유와 서버의 403 이 이 문장을 함께 쓴다. */
    default Optional<String> blockReason(Collection<Role> roles) {
        return allows(roles) ? Optional.empty() : Optional.of(deniedMessage());
    }

    /** 등급이 모자라면 던질 예외. 경로 가드가 쓴다. 예외는 도메인이 만든다. */
    default Optional<RuntimeException> denial(Collection<Role> roles, Supplier<? extends RuntimeException> denied) {
        return allows(roles) ? Optional.empty() : Optional.of(denied.get());
    }
}
