package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.FieldBoundBadRequestException;

/**
 * 올린 BIOS 자료가 받을 수 없는 모양이다(S23-2-1): 버전 표기 · 빈 파일 · 크기 · 형식(파서가 읽지 못함). 어느 입력 칸의
 * 문제인지 함께 들어 폼이 그 칸에 문구를 붙인다.
 */
public class BiosMaterialFormatException extends FieldBoundBadRequestException {

    public static final String FIELD_VERSION = "biosVersion";
    public static final String FIELD_FILE = "file";

    public BiosMaterialFormatException(String message, String fieldName) {
        super(message, fieldName);
    }
}
