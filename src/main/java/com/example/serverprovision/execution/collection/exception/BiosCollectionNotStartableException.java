package com.example.serverprovision.execution.collection.exception;

import com.example.serverprovision.global.exception.ConflictException;

/** 서버나 펌웨어의 지금 상태로는 BIOS 자료 수집을 시작할 수 없다. 사유는 화면의 비활성 사유와 같은 판정에서 온다. */
public class BiosCollectionNotStartableException extends ConflictException {

    public BiosCollectionNotStartableException(String reason) {
        super(reason);
    }
}
