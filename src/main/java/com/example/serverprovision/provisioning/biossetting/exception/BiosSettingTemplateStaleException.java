package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.ConflictException;

/**
 * 수정 화면을 연 뒤 그 템플릿이 바뀐 채로 저장하려 할 때 던진다(409). 그대로 저장하면 그 사이의 변경을 덮는다.
 * 다른 창의 저장이나 BIOS 펌웨어 승인 창의 호환 추가가 그 사이의 변경이다.
 */
public class BiosSettingTemplateStaleException extends ConflictException {

    public BiosSettingTemplateStaleException() {
        super("이 템플릿이 그 사이 바뀌었습니다. 화면을 다시 열어야 합니다.");
    }
}
