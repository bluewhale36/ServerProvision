package com.example.serverprovision.provisioning.biossetting.enums;

/**
 * BIOS 펌웨어를 템플릿의 기준이나 호환으로 삼을 수 없는 사유. 펌웨어의 상태만 본다.
 * 선택지의 비활성 사유와 서버의 거절 문구가 같은 문장을 쓴다. 기준 펌웨어가 이 상태가 되면 그 템플릿은 수정할 수 없다.
 */
public enum BiosTemplateFirmwareBlock {

    IN_TRASH("휴지통에 있는 펌웨어는 고를 수 없습니다.",
            "기준 펌웨어가 휴지통에 있어 수정할 수 없습니다. 기준 펌웨어를 복구하거나 다른 펌웨어를 기준으로 복제해야 합니다."),
    NOT_APPROVED("승인되지 않은 펌웨어는 고를 수 없습니다.",
            "기준 펌웨어가 승인되지 않은 상태라 수정할 수 없습니다. 기준 펌웨어를 승인하거나 다른 펌웨어를 기준으로 복제해야 합니다."),
    NO_MATERIAL("BIOS 자료가 없는 펌웨어는 고를 수 없습니다.",
            "기준 펌웨어의 BIOS 자료가 없어 수정할 수 없습니다. 다른 펌웨어를 기준으로 복제해야 합니다."),
    UNREADABLE_MATERIAL("BIOS 자료를 읽을 수 없는 펌웨어는 고를 수 없습니다.",
            "기준 펌웨어의 BIOS 자료를 읽을 수 없어 수정할 수 없습니다. 다른 펌웨어를 기준으로 복제해야 합니다.");

    private final String message;
    private final String baseMessage;

    BiosTemplateFirmwareBlock(String message, String baseMessage) {
        this.message = message;
        this.baseMessage = baseMessage;
    }

    /** 그 펌웨어를 기준이나 호환으로 새로 고르려 할 때의 사유. */
    public String message() {
        return message;
    }

    /** 이미 있는 템플릿의 기준 펌웨어가 이 상태일 때, 그 템플릿을 수정할 수 없는 사유. */
    public String baseMessage() {
        return baseMessage;
    }
}
