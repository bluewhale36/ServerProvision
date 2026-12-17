package com.example.serverprovision.provisioning.setting.exception;

import com.example.serverprovision.global.exception.FieldBoundBadRequestException;

/**
 * BIOS 세팅 템플릿 선택 규칙 위반 (400, field-bound=biosSettingTemplateIds).
 * UI 는 고른 보드의 템플릿만 열고, 선언이 겹치는 템플릿을 잠그고, 템플릿이 빠진 보드가 있으면 저장을 막는다(U10).
 */
public class InvalidBiosTemplateSelectionException extends FieldBoundBadRequestException {

    /** {0} 은 빠진 메인보드 이름이다. 정의서 폼도 이 틀을 받아 제출 전에 막는다. */
    public static final String MISSING_TEMPLATE_PATTERN =
            "고른 메인보드마다 BIOS 세팅 템플릿을 하나 이상 골라야 합니다. (빠진 메인보드: {0})";

    private InvalidBiosTemplateSelectionException(String message) {
        super(message, "biosSettingTemplateIds");
    }

    /** 같은 보드의 두 템플릿이 같은 펌웨어를 선언한다(펌웨어 하나에 적용할 템플릿이 둘). */
    public static InvalidBiosTemplateSelectionException overlappingFirmware(String first, String second, String version) {
        return new InvalidBiosTemplateSelectionException("같은 메인보드의 템플릿 '" + first + "' 와 '" + second
                + "' 가 같은 BIOS 펌웨어(" + version + ")를 기준이나 호환으로 두고 있습니다.");
    }

    /** 고른 보드 가운데 템플릿이 하나도 없는 보드가 있다. 이름은 고른 순서로 모두 적는다(폼의 제출 전 검사와 같다). */
    public static InvalidBiosTemplateSelectionException missingTemplate(String boardModelNames) {
        return new InvalidBiosTemplateSelectionException(MISSING_TEMPLATE_PATTERN.replace("{0}", boardModelNames));
    }

    /** 보드 하나에 BIOS 버전을 지정한 정의서가 그 버전을 선언하지 않은 템플릿을 골랐다(U12). reason 은 정책의 문장이다. */
    public static InvalidBiosTemplateSelectionException pinnedNotDeclared(String templateName, String reason) {
        return new InvalidBiosTemplateSelectionException("BIOS 세팅 템플릿(" + templateName + "): " + reason);
    }

    /** 고른 보드의 템플릿이 아니다. */
    public static InvalidBiosTemplateSelectionException boardMismatch(String templateName) {
        return new InvalidBiosTemplateSelectionException(
                "고른 메인보드의 템플릿이 아닙니다: " + templateName);
    }
}
