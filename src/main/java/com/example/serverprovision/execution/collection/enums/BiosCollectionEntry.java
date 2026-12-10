package com.example.serverprovision.execution.collection.enums;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import lombok.RequiredArgsConstructor;

import java.util.Optional;

/** BIOS 자료 수집을 시작하는 자리. 승인된 펌웨어를 받는지가 자리마다 다르다. */
@RequiredArgsConstructor
public enum BiosCollectionEntry {

    /** 서버 개요. 미승인 펌웨어의 자료를 처음 받는 자리라 승인된 펌웨어는 받지 않는다. */
    SERVER_OVERVIEW("승인된 펌웨어로는 서버 개요에서 BIOS 자료를 수집할 수 없습니다."),
    /** BIOS 파일 관리의 펌웨어 칸. 승인된 펌웨어의 자료도 다시 받는다. */
    FIRMWARE_PANEL(null);

    private final String approvedBlockReason;

    /** 이 자리에서 승인된 펌웨어를 막는 사유. 막지 않으면 빈 값. */
    public Optional<String> approvedBlock(BoardBIOS bios) {
        return bios.isApproved() ? Optional.ofNullable(approvedBlockReason) : Optional.empty();
    }
}
