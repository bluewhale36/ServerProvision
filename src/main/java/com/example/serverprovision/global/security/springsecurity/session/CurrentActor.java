package com.example.serverprovision.global.security.springsecurity.session;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.global.security.springsecurity.domain.UserDetails_Impl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.Set;

/**
 * 지금 요청한 웹 사용자의 권한과 이름. 세션 컨텍스트에서 읽는다 — {@code @AuthenticationPrincipal} 은 보안 MVC 통합이 없는
 * 슬라이스 테스트에서 풀리지 않는다(U7 선례를 S23-2-1 에서 공용으로 올림).
 */
public final class CurrentActor {

    private CurrentActor() {
    }

    public static Set<Role> roles() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return Set.of();
        }
        return Role.fromAuthorityNames(auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
    }

    /** 웹 계정으로 로그인한 principal. 인증이 없거나 익명, 게스트 채널이면 비어 있다. */
    public static Optional<UserDetails_Impl> webPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof UserDetails_Impl principal ? Optional.of(principal) : Optional.empty();
    }

    /** 사용자 이름. 인증이 없으면 {@code null}. */
    public static String name() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : auth.getName();
    }
}
