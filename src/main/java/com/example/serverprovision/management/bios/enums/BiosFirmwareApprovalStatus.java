package com.example.serverprovision.management.bios.enums;

/** BIOS 펌웨어의 승인 상태. 최고 관리자가 승인한 펌웨어만 굽기 목표와 정의서의 선택지가 된다. */
public enum BiosFirmwareApprovalStatus {

    UNVERIFIED("미검증"),
    APPROVED("승인");

    private final String label;

    BiosFirmwareApprovalStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
