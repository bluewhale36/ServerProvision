package com.example.serverprovision.global.security.springsecurity.authorization;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 한 경로 묶음의 요청을 등급으로 막는다. 등급이 모자라면 도메인이 준 예외를 던지고, 그 예외는 다른 도메인 예외처럼 advice 가
 * 403 응답으로 바꾼다. 요청이 많은 자원에서 핸들러마다 판정을 넣다 하나를 빠뜨리는 일을 막으려고 경로에 건다.
 * 목록과 상세는 누구나 보므로 자원 경로 전체에는 상태를 바꾸는 요청만 막는 쪽을, 등록과 수정 화면에는 여는 요청까지 막는 쪽을 건다.
 */
public final class RoleGuardInterceptor implements HandlerInterceptor {

    private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final Function<Collection<Role>, Optional<RuntimeException>> denial;
    private final boolean readsPass;

    private RoleGuardInterceptor(Function<Collection<Role>, Optional<RuntimeException>> denial, boolean readsPass) {
        this.denial = denial;
        this.readsPass = readsPass;
    }

    /**
     * 상태를 바꾸는 요청(GET, HEAD, OPTIONS 가 아닌 것)만 막는다.
     *
     * @param denial 이 등급으로 할 수 없으면 던질 예외, 할 수 있으면 빈 값
     */
    public static RoleGuardInterceptor forMutations(Function<Collection<Role>, Optional<RuntimeException>> denial) {
        return new RoleGuardInterceptor(denial, true);
    }

    /** 읽는 요청까지 막는다. 열어도 제출이 반드시 거절될 등록, 수정 화면의 경로에 건다. */
    public static RoleGuardInterceptor forEveryRequest(Function<Collection<Role>, Optional<RuntimeException>> denial) {
        return new RoleGuardInterceptor(denial, false);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (readsPass && READ_METHODS.contains(request.getMethod())) {
            return true;
        }
        denial.apply(CurrentActor.roles()).ifPresent(denied -> {
            throw denied;
        });
        return true;
    }
}
