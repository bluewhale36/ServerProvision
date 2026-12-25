package com.example.serverprovision.management.bios.enums;

/** BIOS 펌웨어의 승인, 승인 취소, 승인 뒤 변경을 막는 사유. 화면의 비활성 사유와 409 본문이 같은 문장이다. */
public enum BiosFirmwareApprovalBlock {

    TRASHED("휴지통에 있는 펌웨어는 승인할 수 없습니다."),
    DISABLED("비활성 펌웨어는 승인할 수 없습니다."),
    MATERIALS_MISSING("속성 JSON 과 메뉴 XML 이 모두 있어야 승인할 수 있습니다."),
    MATERIALS_STALE("내용이 바뀌기 전에 받은 BIOS 자료입니다. 자료를 다시 받은 뒤에 승인할 수 있습니다."),
    MATERIALS_UNREADABLE("BIOS 자료를 읽을 수 없는 펌웨어는 승인할 수 없습니다."),
    ALREADY_APPROVED("이미 승인된 펌웨어입니다."),
    NOT_APPROVED("승인된 펌웨어만 승인을 취소할 수 있습니다."),
    LOCKED("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.");

    private final String message;

    BiosFirmwareApprovalBlock(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
