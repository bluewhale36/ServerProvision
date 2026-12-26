package com.example.serverprovision.execution.asset.enums;

/** 구획 봉인이 끝난 모양. 화면 알림의 색(모델 값 이름)과 첫 문장을 정한다. */
public enum SealOutcome {

    SEALED("flashMessage", "무결성을 봉인했습니다."),
    /** 일부만 봉인했다. 봉인된 파일은 이미 새 기준이다. */
    PARTIAL("flashWarning", "봉인하지 못한 파일이 있습니다."),
    /** 하나도 봉인하지 못했다. */
    FAILED("flashError", "봉인하지 못한 파일이 있습니다.");

    private final String flashAttribute;
    private final String lead;

    SealOutcome(String flashAttribute, String lead) {
        this.flashAttribute = flashAttribute;
        this.lead = lead;
    }

    public static SealOutcome of(int sealed, int failed) {
        if (failed == 0) {
            return SEALED;
        }
        return sealed > 0 ? PARTIAL : FAILED;
    }

    public String flashAttribute() {
        return flashAttribute;
    }

    public String lead() {
        return lead;
    }
}
