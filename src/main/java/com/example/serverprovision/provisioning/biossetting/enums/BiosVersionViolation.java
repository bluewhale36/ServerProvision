package com.example.serverprovision.provisioning.biossetting.enums;

/** 관리자가 입력한 BIOS 버전의 위반 종류와 화면 문구. */
public enum BiosVersionViolation {

    BLANK("BIOS 버전을 입력해야 합니다."),
    NOT_ALLOWED("BIOS 버전은 영문, 숫자, 점, 밑줄, 하이픈으로 64 자까지 입력해야 합니다.");

    private final String message;

    BiosVersionViolation(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
