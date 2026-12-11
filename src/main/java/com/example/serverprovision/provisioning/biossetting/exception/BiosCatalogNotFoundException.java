package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.NotFoundException;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;

/**
 * 편집 화면을 그 BIOS 펌웨어의 자료로 열 수 없을 때 던진다(404). 주소를 직접 넣었을 때의 안전망이다.
 * 정상 흐름은 기준 펌웨어 선택 화면과 상세의 [수정] 이 같은 판정({@code BiosTemplateFirmwarePolicy.eligibilityBlock})으로 먼저 막는다.
 */
public class BiosCatalogNotFoundException extends NotFoundException {

    private BiosCatalogNotFoundException(String message) {
        super(message);
    }

    /** 기준으로 고를 수 없는 펌웨어로 작성 화면을 열려 했다. */
    public static BiosCatalogNotFoundException notSelectable(BiosTemplateFirmwareBlock block) {
        return new BiosCatalogNotFoundException(block.message());
    }

    /** 기준 펌웨어를 쓸 수 없게 된 템플릿의 수정 화면을 열거나 수정을 보냈다. */
    public static BiosCatalogNotFoundException baseUnusable(BiosTemplateFirmwareBlock block) {
        return new BiosCatalogNotFoundException(block.baseMessage());
    }
}
