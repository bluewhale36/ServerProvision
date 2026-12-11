package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.ConflictException;

/** BMC 에서 받은 자료와 충돌하는 업로드 · 삭제(S23-2-1). 정상 화면에서는 그 행의 버튼이 막혀 있다. */
public class BiosMaterialConflictException extends ConflictException {

    public BiosMaterialConflictException(String message) {
        super(message);
    }
}
