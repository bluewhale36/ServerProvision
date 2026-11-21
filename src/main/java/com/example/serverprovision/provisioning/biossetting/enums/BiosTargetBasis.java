package com.example.serverprovision.provisioning.biossetting.enums;

import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;

/**
 * 해석의 '목표 버전' 을 어떻게 정했는가(S23-2-1 D12). 배지와 할당 사유에 붙는 설명이 이 근거마다 다르다.
 * 편집기는 보드의 1위 번들을, 할당 판정은 그 할당이 끝났을 때 서버가 돌릴 버전을 목표로 삼는다.
 */
public enum BiosTargetBasis {

    /** 편집기 · 템플릿 저장: 보드의 순위 1위 활성 번들. */
    TOP_BUNDLE {
        @Override
        public String note(BiosVersion target, BiosVersion used, boolean hit) {
            if (target == null) {
                return "목표 번들 없음";
            }
            return hit ? null : "목표 " + target + " 자료 없음";
        }
    },
    /** 할당 판정: 굽기 목표 버전 또는 진단이 본 서버의 현재 버전. */
    EXPECTED {
        @Override
        public String note(BiosVersion target, BiosVersion used, boolean hit) {
            return hit ? null : "목표 " + target + " 자료 없음";
        }
    },
    /** 할당 판정인데 판정 버전을 모른다(굽지 않고 서버 현재 버전도 미상): 1위 번들로 대신한다. */
    UNKNOWN {
        @Override
        public String note(BiosVersion target, BiosVersion used, boolean hit) {
            if (target == null) {
                return "판정 버전 미상";
            }
            return hit ? "판정 버전 미상, 1위 번들 " + target + " 기준"
                    : "판정 버전 미상, 1위 번들 " + target + " 자료 없음";
        }
    };

    /**
     * 목표와 실제로 쓴 버전의 관계를 한 구로 설명한다. 목표 그대로를 썼고 설명할 것이 없으면 {@code null}.
     *
     * @param hit 목표 버전의 레지스트리를 그대로 썼는가
     */
    public abstract String note(BiosVersion target, BiosVersion used, boolean hit);
}
