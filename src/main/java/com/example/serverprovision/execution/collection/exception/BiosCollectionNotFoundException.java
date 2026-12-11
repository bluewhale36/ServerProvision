package com.example.serverprovision.execution.collection.exception;

import com.example.serverprovision.global.exception.NotFoundException;

import java.util.UUID;

/** 그 서버에 그런 수집 기록이 없다. 다른 서버의 기록을 가리키는 요청도 여기에 든다. */
public class BiosCollectionNotFoundException extends NotFoundException {

    public BiosCollectionNotFoundException(UUID guestServerId, Long collectionId) {
        super("BIOS 자료 수집 기록을 찾을 수 없습니다. server=" + guestServerId + ", collection=" + collectionId);
    }
}
