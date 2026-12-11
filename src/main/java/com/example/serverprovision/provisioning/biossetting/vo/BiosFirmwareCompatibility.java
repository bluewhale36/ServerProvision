package com.example.serverprovision.provisioning.biossetting.vo;

import java.util.List;

/**
 * 템플릿의 값을 한 BIOS 펌웨어에 대 본 결과.
 *
 * @param mismatches  템플릿이 바꾸는 속성 가운데 그 펌웨어와 맞지 않는 것. 비어 있으면 호환이다
 * @param differences 템플릿이 바꾸지 않은 속성 가운데 기준 펌웨어와 그 펌웨어가 다른 것
 */
public record BiosFirmwareCompatibility(List<BiosStaleValue> mismatches, List<BiosRegistryDifference> differences) {

    public BiosFirmwareCompatibility {
        mismatches = List.copyOf(mismatches);
        differences = List.copyOf(differences);
    }

    public boolean compatible() {
        return mismatches.isEmpty();
    }
}
