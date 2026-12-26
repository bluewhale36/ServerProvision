package com.example.serverprovision.management.bios.exception;

import com.example.serverprovision.global.lifecycle.exception.ResourceInUseException;

/** 다른 작업이 쓰고 있는 BIOS 펌웨어의 휴지통 이동, 승인, 자료 올리기를 거절한다. 사유는 쓰고 있는 쪽이 준다. */
public class BiosFirmwareInUseException extends ResourceInUseException {

    public BiosFirmwareInUseException(String reason) {
        super(reason);
    }
}
