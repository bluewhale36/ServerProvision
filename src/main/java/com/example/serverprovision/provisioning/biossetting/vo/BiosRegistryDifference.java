package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.biossetting.enums.BiosRegistryDifferenceKind;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;

/**
 * 기준 펌웨어와 다른 펌웨어의 속성 JSON 이 한 속성에서 다른 점 1 건.
 *
 * @param displayName   그 속성의 화면 이름. 기준 펌웨어에 있으면 기준의 것이다
 * @param baseValue     기준 펌웨어 쪽의 값 표기. 견줄 값이 없는 종류는 null 이다
 * @param firmwareValue 견주는 펌웨어 쪽의 값 표기
 */
public record BiosRegistryDifference(
        BiosRegistryDifferenceKind kind,
        BiosAttributeName name,
        String displayName,
        String baseValue,
        String firmwareValue
) {
}
