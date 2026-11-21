package com.example.serverprovision.provisioning.biossetting.enums;

import com.example.serverprovision.global.exception.DomainException;
import com.example.serverprovision.management.board.enums.BoardAction;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialConflictException;

/**
 * BIOS 자료 업로드 · 삭제를 막는 사유(S23-2-1). 화면의 disabled tooltip 과 서버가 던지는 예외가 같은 상수에서 나온다.
 */
public enum BiosMaterialBlock {

    NOT_ADMIN(BoardAction.MATERIAL_MANAGE.deniedMessage()) {
        @Override
        public DomainException toException() {
            return new BoardAccessDeniedException(BoardAction.MATERIAL_MANAGE);
        }
    },
    CAPTURED_EXISTS("BMC 에서 받은 자료가 이미 있습니다.") {
        @Override
        public DomainException toException() {
            return new BiosMaterialConflictException(message());
        }
    },
    CAPTURED_NOT_DELETABLE("BMC 에서 받은 자료는 지울 수 없습니다.") {
        @Override
        public DomainException toException() {
            return new BiosMaterialConflictException(message());
        }
    };

    private final String message;

    BiosMaterialBlock(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }

    public abstract DomainException toException();
}
