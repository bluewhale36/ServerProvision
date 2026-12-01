package com.example.serverprovision.provisioning.biossetting.enums;

import com.example.serverprovision.global.exception.DomainException;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;
import com.example.serverprovision.management.bios.exception.ApprovedBiosLockedException;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialConflictException;

/** BIOS 자료를 올리거나 지우지 못하게 막는 사유. 화면의 비활성 사유와 서버가 던지는 예외가 같은 상수에서 나온다. */
public enum BiosMaterialBlock {

    NOT_ADMIN(BiosAction.MATERIAL_MANAGE.deniedMessage()) {
        @Override
        public DomainException toException() {
            return new BiosAccessDeniedException(BiosAction.MATERIAL_MANAGE);
        }
    },
    APPROVED_LOCKED(BiosFirmwareApprovalBlock.LOCKED.message()) {
        @Override
        public DomainException toException() {
            return new ApprovedBiosLockedException();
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
