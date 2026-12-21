package com.example.serverprovision.global.redfish;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/** HF58 — 요청을 보낸 뒤 응답을 잃은 실패와 연결을 맺지 못한 실패를 원인 예외로 가른다. */
class RedfishRequestExceptionTest {

    private static RedfishRequestException connectFailed(IOException cause) {
        return new RedfishRequestException(RedfishError.CONNECT_FAILED, "POST /reset",
                new ResourceAccessException("I/O error", cause));
    }

    @Test
    @DisplayName("응답 시한을 넘긴 실패는 응답 상실이다")
    void responseTimeout_isResponseLost() {
        assertThat(connectFailed(new HttpTimeoutException("request timed out")).responseLost()).isTrue();
    }

    @Test
    @DisplayName("연결 시한과 연결 거부는 요청이 나가지 않았으므로 응답 상실이 아니다")
    void connectFailures_areNotResponseLost() {
        assertThat(connectFailed(new HttpConnectTimeoutException("connect timed out")).responseLost()).isFalse();
        assertThat(connectFailed(new ConnectException("Connection refused")).responseLost()).isFalse();
    }

    @Test
    @DisplayName("BMC 가 오류로 답했거나 원인이 없는 실패는 응답 상실이 아니다")
    void answeredOrCauseless_areNotResponseLost() {
        var answered = new RedfishRequestException(RedfishError.PROTOCOL, "400",
                new HttpClientErrorException(HttpStatus.BAD_REQUEST));
        var causeless = new RedfishRequestException(RedfishError.CONNECT_FAILED, "연결 불가", null);

        assertThat(answered.responseLost()).isFalse();
        assertThat(causeless.responseLost()).isFalse();
    }
}
