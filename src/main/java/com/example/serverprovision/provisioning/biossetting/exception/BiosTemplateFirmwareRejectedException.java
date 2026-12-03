package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.ConflictException;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;

/**
 * 템플릿의 기준이나 호환으로 삼을 수 없는 BIOS 펌웨어를 보냈거나, 호환 펌웨어와 맞지 않는 값으로 저장하려 할 때 던진다(409).
 * 화면이 선택지와 [저장] 을 같은 판정으로 먼저 막으므로, 주소를 직접 넣은 요청과 동시 조작에서만 닿는다.
 */
public class BiosTemplateFirmwareRejectedException extends ConflictException {

    private BiosTemplateFirmwareRejectedException(String message) {
        super(message);
    }

    /** 휴지통에 있거나 승인되지 않은 펌웨어를 기준이나 호환으로 고르려 했다. */
    public static BiosTemplateFirmwareRejectedException ineligible(String firmwareVersion, BiosTemplateFirmwareBlock block) {
        return new BiosTemplateFirmwareRejectedException("BIOS 펌웨어 " + firmwareVersion + ": " + block.message());
    }

    /** 호환 펌웨어와 맞지 않는 값이 있다. 문장은 {@code BiosTemplateFirmwarePolicy.mismatchReason} 이 만든다. */
    public static BiosTemplateFirmwareRejectedException mismatched(String reason) {
        return new BiosTemplateFirmwareRejectedException(reason);
    }

    public static BiosTemplateFirmwareRejectedException baseAsCompatible() {
        return new BiosTemplateFirmwareRejectedException("기준 펌웨어는 호환 펌웨어로 추가할 수 없습니다.");
    }
}
