package com.example.serverprovision.management.bios.exception;

import com.example.serverprovision.global.exception.ConflictException;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;

/** 승인된 BIOS 펌웨어의 버전이나 자료를 바꾸려는 요청. 승인의 근거가 그 버전과 그 자료라서 막는다. */
public class ApprovedBiosLockedException extends ConflictException {

    public ApprovedBiosLockedException() {
        super(BiosFirmwareApprovalBlock.LOCKED.message());
    }
}
