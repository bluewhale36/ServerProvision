package com.example.serverprovision.execution.collection.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** BIOS 자료 수집 한 건의 결과. */
@Getter
@RequiredArgsConstructor
public enum BiosCollectionOutcome {

    RUNNING("진행 중"),
    SUCCEEDED("성공"),
    FAILED("실패"),
    /** 받은 자료가 승인된 자료와 달라 바꾸지 않았다. 실패가 아니다. */
    NEEDS_REVIEW("확인 필요");

    public static final String REVIEW_MESSAGE = "BMC 에서 받은 BIOS 자료를 저장하지 않았습니다.";
    public static final String REVIEW_NEXT_STEP = "자료를 바꾸려면 최고 관리자가 승인을 취소한 뒤 다시 수집해야 합니다.";

    private final String label;
}
