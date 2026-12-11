package com.example.serverprovision.execution.engine.phase;

/**
 * 게스트 보고 없이 phase 진행이 멈춘 사유. 실행기는 이 사유로 열린 원장 행을 닫고 발급한 자원을 거둔다.
 * 호출 지점은 {@link PhaseExecutorRegistry#notifyHalted} 하나다.
 */
public enum PhaseHaltCause {

    /** 운영자가 수동으로 실패 전환했다. */
    OPERATOR_FAILED("운영자 수동 실패 전환"),
    /** 운영자가 서버를 회수했다. 진행 신호는 바뀌지 않는다(운영 상태는 회수 시각에서 도출한다). */
    DECOMMISSIONED("서버 회수"),
    /** 자원 결손 대기 시한이 지나 실패로 바뀌었다. */
    HOLD_EXPIRED("자원 결손 대기 시한 만료");

    private final String detail;

    PhaseHaltCause(String detail) {
        this.detail = detail;
    }

    /** 원장 행의 운영 기록(detail)에 남길 말. */
    public String detail() {
        return detail;
    }
}
