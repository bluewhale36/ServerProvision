package com.example.serverprovision.management.board.enums;

/** 지원 승인 · 해제를 막는 보드 상태(S23-2-3). 자료 사유는 승인 전제 SPI 가 준다. */
public enum BoardSupportBlock {

    ALREADY_SUPPORTED("이미 지원으로 승인된 보드입니다."),
    DISABLED("비활성 보드는 지원으로 바꿀 수 없습니다."),
    ALREADY_UNVERIFIED("이미 미검증 상태입니다.");

    private final String message;

    BoardSupportBlock(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
