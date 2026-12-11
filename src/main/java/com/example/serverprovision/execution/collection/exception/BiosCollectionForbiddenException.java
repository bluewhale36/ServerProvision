package com.example.serverprovision.execution.collection.exception;

import com.example.serverprovision.global.exception.DomainException;
import com.example.serverprovision.management.bios.enums.BiosAction;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** 관리자 등급이 아닌 사용자가 BIOS 자료 수집을 시작하거나 재시도하려 할 때의 거절. 화면은 그 등급에게 버튼을 두지 않는다. */
@ResponseStatus(HttpStatus.FORBIDDEN)
public class BiosCollectionForbiddenException extends DomainException {

    public BiosCollectionForbiddenException() {
        super(BiosAction.COLLECT.deniedMessage());
    }
}
