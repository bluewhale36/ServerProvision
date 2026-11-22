package com.example.serverprovision.execution.enums;

/**
 * BMC 계정 표준화가 끝난 상태다(S23-2-4). 표준 자격으로 열린 두 경우에만 진단 시점 레지스트리 채집이 이어진다.
 */
public enum BmcAccountOutcome {

    /** 표준 자격으로 이미 열린다. */
    ALREADY_STANDARD(true),
    /** 공장 기본에서 표준 계정으로 바꾸고 새 자격으로 열리는 것을 확인했다. */
    STANDARDIZED(true),
    /** 재료가 없다: BMC 주소, 표준 비밀번호, 보드 시리얼 중 하나. */
    SKIPPED(false),
    /** BMC 에 닿지 못했거나 비밀번호 교체가 덜 끝났다. 다음 진단 때 다시 한다. */
    UNREACHABLE(false),
    /** 자격 거부, 신원 불일치, 반영 확인 실패. 원장에 실패 행이 남는다. */
    FAILED(false);

    private final boolean standardReady;

    BmcAccountOutcome(boolean standardReady) {
        this.standardReady = standardReady;
    }

    public boolean standardReady() {
        return standardReady;
    }
}
