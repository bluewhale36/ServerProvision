package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.biossetting.enums.BiosTargetBasis;

/**
 * 레지스트리 해석의 목표 버전과 그 근거(S23-2-1 D12). 버전이 없을 수 있다(1위 번들 없음 · 판정 버전 미상이고 번들도 없음).
 */
public record BiosVersionTarget(BiosVersion version, BiosTargetBasis basis) {

    public BiosVersionTarget {
        if (basis == null) {
            throw new IllegalArgumentException("목표 근거가 없습니다.");
        }
        if (basis == BiosTargetBasis.EXPECTED && version == null) {
            throw new IllegalArgumentException("판정 버전 근거에는 버전이 있어야 합니다.");
        }
    }

    public static BiosVersionTarget topBundle(BiosVersion version) {
        return new BiosVersionTarget(version, BiosTargetBasis.TOP_BUNDLE);
    }

    public static BiosVersionTarget expected(BiosVersion version) {
        return new BiosVersionTarget(version, BiosTargetBasis.EXPECTED);
    }

    public static BiosVersionTarget unknown(BiosVersion topBundle) {
        return new BiosVersionTarget(topBundle, BiosTargetBasis.UNKNOWN);
    }

    public boolean hasVersion() {
        return version != null;
    }
}
