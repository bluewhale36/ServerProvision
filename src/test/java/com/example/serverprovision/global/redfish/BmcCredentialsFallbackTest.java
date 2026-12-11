package com.example.serverprovision.global.redfish;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * E1.6 CP4 — 폴백 순회의 캐시 배선(D-3). 성공을 기억하고 다음 순회가 그 후보부터 시도하는지,
 * 자격 무관 실패(연결 등)에서는 기억이 남지 않는지를 검증한다.
 */
class BmcCredentialsFallbackTest {

    private static final RedfishTarget TARGET = new RedfishTarget("10.0.0.9", "SERIAL123");

    private final BmcCredentialsResolver resolver = new BmcCredentialsResolver("admin", "standard-pw");
    private final BmcCredentialsMemory memory = new BmcCredentialsMemory();
    private final BmcCredentialsFallback fallback = new BmcCredentialsFallback(resolver, memory);

    private static RedfishRequestException unauthorized() {
        return new RedfishRequestException(RedfishError.AUTH_FAILED, "GET /x — 자격증명 거부(401)", null);
    }

    @Test
    @DisplayName("신품 재연 — 첫 순회는 표준 401 → 공장 기본 성공, 다음 순회는 공장 기본부터 시도한다")
    void success_remembered_reordersNextAttempt() {
        List<String> attempted = new ArrayList<>();

        String first = fallback.attempt(TARGET, c -> {
            attempted.add(c.source());
            if ("표준 계정".equals(c.source())) {
                throw unauthorized();
            }
            return "ok";
        });
        String second = fallback.attempt(TARGET, c -> {
            attempted.add(c.source());
            if ("표준 계정".equals(c.source())) {
                throw unauthorized();
            }
            return "ok";
        });

        assertThat(first).isEqualTo("ok");
        assertThat(second).isEqualTo("ok");
        // 첫 순회: 표준 → 공장 기본(2회 시도). 둘째 순회: 캐시로 공장 기본이 앞 — 한 번에 끝난다.
        assertThat(attempted).containsExactly("표준 계정", "공장 기본(보드 시리얼)", "공장 기본(보드 시리얼)");
    }

    @Test
    @DisplayName("보낼 자격 증명 후보가 없으면 아무것도 보내지 않는다. 그 예외는 요청이 적용되지 않았다고 알린다")
    void noCandidate_sendsNothingAndIsNotApplied() {
        BmcCredentialsFallback withoutCandidates = new BmcCredentialsFallback(new BmcCredentialsResolver("admin", ""), memory);
        List<String> attempted = new ArrayList<>();

        assertThatThrownBy(() -> withoutCandidates.attempt(new RedfishTarget("10.0.0.9", null), c -> {
            attempted.add(c.source());
            return "ok";
        })).isInstanceOfSatisfying(RedfishRequestException.class, e -> {
            assertThat(e.getError()).isEqualTo(RedfishError.AUTH_FAILED);
            assertThat(e.notApplied()).isTrue();
        });
        assertThat(attempted).isEmpty();
    }

    @Test
    @DisplayName("요청의 운명을 밝히지 않고 만든 예외는 알 수 없음이다. 거절로 닫는 쪽이 아니라 기다리는 쪽으로 틀린다")
    void fateDefaultsToUnknown() {
        assertThat(unauthorized().notApplied()).isFalse();
    }

    @Test
    @DisplayName("자격 무관 실패(연결 불가)는 기억을 남기지 않는다")
    void connectFailure_notRemembered() {
        assertThatThrownBy(() -> fallback.attempt(TARGET, c -> {
            throw new RedfishRequestException(RedfishError.CONNECT_FAILED, "GET /x — 연결 실패", null);
        })).isInstanceOf(RedfishRequestException.class);

        List<String> attempted = new ArrayList<>();
        fallback.attempt(TARGET, c -> {
            attempted.add(c.source());
            return "ok";
        });
        assertThat(attempted).containsExactly("표준 계정");   // 재정렬 없음 — 원 순서 유지
    }
}
