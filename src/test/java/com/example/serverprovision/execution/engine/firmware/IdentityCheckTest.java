package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.global.redfish.RedfishError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 신원이 맞지 않은 결과는 어느 갈래든 화면에 낼 사유 문장을 가진다. */
class IdentityCheckTest {

    @Test
    @DisplayName("다른 장비가 답함: 원장 문장에 마침표를 붙인 문장이고, 원장 문장 자체는 마침표가 없다")
    void mismatched() {
        assertThat(IdentityCheck.MISMATCH_DETAIL).isEqualTo("응답한 장비의 보드 시리얼이 이 서버와 다릅니다");
        assertThat(IdentityCheck.mismatched().refusalReason())
                .isEqualTo("응답한 장비의 보드 시리얼이 이 서버와 다릅니다.");
    }

    @Test
    @DisplayName("닿지 못함: 실린 까닭이 있으면 그 문장이다")
    void unreachableWithCause() {
        assertThat(IdentityCheck.unreachable(IdentityFailure.RESPONDED_WITHOUT_IDENTITY,
                RedfishError.AUTH_FAILED.getUserMessage()).refusalReason())
                .isEqualTo(RedfishError.AUTH_FAILED.getUserMessage());
    }

    @Test
    @DisplayName("닿지 못함: 실린 까닭이 없으면 신원 쪽 문장이다")
    void unreachableWithoutCause() {
        assertThat(IdentityCheck.unreachable(IdentityFailure.RESPONDED_WITHOUT_IDENTITY).refusalReason())
                .isEqualTo("BMC 가 응답했지만 신원을 확인하지 못했습니다.");
        assertThat(IdentityCheck.unreachable(IdentityFailure.NO_EXPECTED_SERIAL).refusalReason())
                .isEqualTo("보드 시리얼이 없어 BMC 신원을 확인할 수 없습니다.");
    }

    @Test
    @DisplayName("연결 실패인데 까닭을 받지 못한 결과도 빈 값이 아니라 연결 실패 문장을 낸다")
    void notConnectedWithoutCause_neverBlank() {
        assertThat(IdentityCheck.unreachable(IdentityFailure.NOT_CONNECTED).refusalReason())
                .isEqualTo(RedfishError.CONNECT_FAILED.getUserMessage());
        assertThat(IdentityCheck.of(BmcIdentity.UNREACHABLE).refusalReason()).isNotBlank();
    }

    @Test
    @DisplayName("신원이 맞은 결과에 사유를 물으면 잘못된 호출이다")
    void matchedHasNoReason() {
        assertThatThrownBy(() -> IdentityCheck.matched().refusalReason()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("까닭을 실어도 접촉 기록의 판정은 그대로다")
    void causeDoesNotChangeContactEffect() {
        assertThat(IdentityCheck.unreachable(IdentityFailure.NOT_CONNECTED, "문장").contactEffect())
                .isEqualTo(IdentityCheck.unreachable(IdentityFailure.NOT_CONNECTED).contactEffect());
    }
}
