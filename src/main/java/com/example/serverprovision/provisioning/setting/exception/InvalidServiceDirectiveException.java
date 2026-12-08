package com.example.serverprovision.provisioning.setting.exception;

import com.example.serverprovision.global.exception.FieldBoundBadRequestException;

/**
 * 리눅스 OS 설정의 서비스 지시 규칙 위반 (400, field-bound=services). 폼은 이 400 의 필드 오류를 서비스 표 옆에 그린다.
 */
public class InvalidServiceDirectiveException extends FieldBoundBadRequestException {

    private InvalidServiceDirectiveException(String message) {
        super(message, "services");
    }

    /** 같은 서비스에 지시가 둘이다(켜기와 끄기 포함) — 관측 상태 하나에 두 지시를 대조해 OS 설정 판정이 반드시 실패한다. */
    public static InvalidServiceDirectiveException duplicateName(String name) {
        return new InvalidServiceDirectiveException(
                "서비스(" + name + ")가 두 번 있습니다. 같은 서비스는 켜기나 끄기 중 하나만 정해야 합니다.");
    }
}
