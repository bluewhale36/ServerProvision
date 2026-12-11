package com.example.serverprovision.provisioning.setting.exception;

import com.example.serverprovision.global.exception.FieldBoundConflictException;

/**
 * 승인되지 않은 BIOS 펌웨어를 정의서가 버전으로 지정하려 할 때의 거절이다. 409 로 답하고 그 선택 칸의 오류로 붙는다.
 * 화면은 승인된 펌웨어만 선택지로 그리므로, 주소로 직접 보낸 요청이나 고르는 사이 승인이 취소된 경우에만 닿는다.
 */
public class UnapprovedFirmwareReferenceException extends FieldBoundConflictException {

    public UnapprovedFirmwareReferenceException(String fieldName, String resourceDescription) {
        super("승인되지 않은 펌웨어는 정의서에 사용할 수 없습니다: " + resourceDescription, fieldName);
    }
}
