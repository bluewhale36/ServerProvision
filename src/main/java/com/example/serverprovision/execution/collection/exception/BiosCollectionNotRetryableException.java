package com.example.serverprovision.execution.collection.exception;

import com.example.serverprovision.global.exception.ConflictException;

/** 재시도할 수 없는 수집이다. 진행 중이거나, 재시도할 수 없는 실패이거나, 서버가 그 뒤에 달라졌다. */
public class BiosCollectionNotRetryableException extends ConflictException {

    public BiosCollectionNotRetryableException(String reason) {
        super(reason);
    }
}
