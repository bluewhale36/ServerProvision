package com.example.serverprovision.provisioning.biossetting.enums;

/**
 * 해석된 레지스트리가 목표 버전의 것인가(E3-3 R3, S23-2-1 개정). 자료 파일 경로가 사라져 출처는 언제나 저장된 자료이고,
 * 남은 구분은 목표 그대로인지 다른 버전으로 대신했는지다. 배지 색과 설명이 이 구분을 따른다.
 */
public enum BiosRegistrySource {

    /** 목표 버전의 레지스트리. */
    TARGET,
    /** 목표 버전의 자료가 없어 해석 순서의 다음 버전(번들 순위 · 최근 시각)으로 대신했다. */
    FALLBACK;

    public boolean isTarget() {
        return this == TARGET;
    }
}
