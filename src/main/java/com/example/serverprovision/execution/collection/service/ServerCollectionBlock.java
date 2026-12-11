package com.example.serverprovision.execution.collection.service;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** BIOS 자료 수집 때문에 서버의 조작이 막히는 두 경우. */
@Getter
@RequiredArgsConstructor
public enum ServerCollectionBlock {

    /** 수집이 진행 중이다. 할당, 개시, 전원 조작, 회수, 새 수집을 모두 막는다. */
    IN_PROGRESS("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.", true),
    /** 굽는 도중의 실패나 버전 불일치로 닫혔다. 할당, 개시, 새 수집을 막고 전원 조작과 회수는 열어 둔다. */
    LOCKED_BY_FAILURE("BIOS 자료 수집이 실패한 서버입니다. 서버를 회수한 뒤 다시 등록해야 합니다.", false);

    private final String message;
    private final boolean blockingPowerAndRecall;
}
