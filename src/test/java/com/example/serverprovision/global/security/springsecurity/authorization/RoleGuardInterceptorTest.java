package com.example.serverprovision.global.security.springsecurity.authorization;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 경로에 거는 등급 가드. 상태를 바꾸는 요청만 막는 쪽은 읽는 요청을 묻지 않고, 화면 경로에 거는 쪽은 읽는 요청도 막는다. */
class RoleGuardInterceptorTest {

    private static final Function<Collection<Role>, Optional<RuntimeException>> DENY =
            roles -> Optional.of(new IllegalStateException("denied"));

    private static MockHttpServletRequest request(String method) {
        return new MockHttpServletRequest(method, "/management/bios/5/bios/7/edit");
    }

    @Test
    @DisplayName("상태 변경 가드: GET, HEAD, OPTIONS 는 판정하지 않고 지나간다")
    void forMutations_readsPass() {
        AtomicInteger asked = new AtomicInteger();
        RoleGuardInterceptor interceptor = RoleGuardInterceptor.forMutations(roles -> {
            asked.incrementAndGet();
            return Optional.of(new IllegalStateException("denied"));
        });

        for (String method : new String[]{"GET", "HEAD", "OPTIONS"}) {
            assertThat(interceptor.preHandle(request(method), new MockHttpServletResponse(), new Object())).isTrue();
        }
        assertThat(asked).hasValue(0);
    }

    @Test
    @DisplayName("상태 변경 가드: POST, PATCH, DELETE, PUT 은 판정해서 막히면 그 예외를 던지고, 되면 지나간다")
    void forMutations_mutationsAreJudged() {
        RoleGuardInterceptor denying = RoleGuardInterceptor.forMutations(DENY);
        RoleGuardInterceptor allowing = RoleGuardInterceptor.forMutations(roles -> Optional.empty());

        for (String method : new String[]{"POST", "PATCH", "DELETE", "PUT"}) {
            assertThatThrownBy(() -> denying.preHandle(request(method), new MockHttpServletResponse(), new Object()))
                    .isInstanceOf(IllegalStateException.class).hasMessage("denied");
            assertThat(allowing.preHandle(request(method), new MockHttpServletResponse(), new Object())).isTrue();
        }
    }

    @Test
    @DisplayName("화면 가드: 화면을 여는 GET 도 판정해서 막히면 그 예외를 던지고, 되면 지나간다")
    void forEveryRequest_readsAreJudged() {
        RoleGuardInterceptor denying = RoleGuardInterceptor.forEveryRequest(DENY);
        RoleGuardInterceptor allowing = RoleGuardInterceptor.forEveryRequest(roles -> Optional.empty());

        for (String method : new String[]{"GET", "POST"}) {
            assertThatThrownBy(() -> denying.preHandle(request(method), new MockHttpServletResponse(), new Object()))
                    .isInstanceOf(IllegalStateException.class).hasMessage("denied");
            assertThat(allowing.preHandle(request(method), new MockHttpServletResponse(), new Object())).isTrue();
        }
    }
}
