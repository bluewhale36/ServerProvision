package com.example.serverprovision.global.redfish;

import lombok.Getter;

import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;

/**
 * {@code RedfishClient} 내부 전용 실패 신호 — 컨트롤러까지 새지 않는다. {@code RedfishPowerService} 가
 * 전부 {@code PowerControlResult} 로 변환하므로 advice 매핑 대상이 아니다(E1.5 §7 — 신규 공개 예외 0).
 */
@Getter
public class RedfishRequestException extends BmcRequestException {

    private final RedfishError error;
    private final RedfishRequestFate fate;

    /** 요청이 적용됐는지 알 수 없는 실패로 만든다. 적용되지 않은 것이 확실할 때만 {@link RedfishRequestFate} 를 받는 쪽을 쓴다. */
    public RedfishRequestException(RedfishError error, String message, Throwable cause) {
        this(error, message, cause, RedfishRequestFate.UNKNOWN);
    }

    public RedfishRequestException(RedfishError error, String message, Throwable cause, RedfishRequestFate fate) {
        super(message, cause);
        this.error = error;
        this.fate = fate;
    }

    @Override
    public boolean authFailure() {
        return error == RedfishError.AUTH_FAILED;
    }

    /** BMC 의 답을 받지 못했는가(연결 거부, 연결 시한, 읽기 시한 초과). 거짓이면 BMC 가 오류로라도 답은 했다. */
    public boolean unanswered() {
        return error == RedfishError.CONNECT_FAILED;
    }

    /**
     * 요청을 보낸 뒤 응답 시한을 넘겼는가. 참이면 BMC 가 요청을 받아 처리했을 수 있다.
     * 연결을 맺지 못한 실패(연결 거부, 연결 시한)는 요청이 나가지 않았으므로 거짓이다.
     */
    public boolean responseLost() {
        for (Throwable cause = getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpConnectTimeoutException) {
                return false;
            }
            if (cause instanceof HttpTimeoutException) {
                return true;
            }
        }
        return false;
    }

    /** 요청이 BMC 에 적용되지 않은 것이 확실한가. 거짓이면 BMC 가 요청을 받아 처리했을 수 있다. */
    public boolean notApplied() {
        return fate == RedfishRequestFate.NOT_APPLIED;
    }
}
