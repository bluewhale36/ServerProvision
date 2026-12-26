package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.ConflictException;

/** 쓰이고 있는 템플릿의 삭제를 거절한다(409). 화면이 같은 사유로 버튼을 먼저 막으므로 직접 보낸 요청이나 경합에서만 난다. */
public class BiosSettingTemplateInUseException extends ConflictException {

    public BiosSettingTemplateInUseException(String reason) {
        super(reason);
    }
}
