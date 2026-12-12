package com.example.serverprovision.management.board.enums;

/** 메인보드 지원 상태(S23-2-3). 최고 관리자가 BIOS 자료 준비와 현장 검증을 확인해 '지원' 으로 승인한다. */
public enum BoardSupportStatus {

    UNVERIFIED("미검증"),
    SUPPORTED("지원");

    private final String label;

    BoardSupportStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
