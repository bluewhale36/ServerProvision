package com.example.serverprovision.management.bios.exception;

import com.example.serverprovision.global.exception.ConflictException;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;

/** 전제가 모자라거나 이미 그 상태인 BIOS 펌웨어의 승인, 승인 취소. 정상 화면에서는 버튼이 막혀 있다. */
public class BiosFirmwareApprovalRejectedException extends ConflictException {

    public BiosFirmwareApprovalRejectedException(BiosFirmwareApprovalBlock block) {
        super(block.message());
    }
}
