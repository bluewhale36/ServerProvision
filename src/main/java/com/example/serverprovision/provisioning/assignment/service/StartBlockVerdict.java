package com.example.serverprovision.provisioning.assignment.service;

import java.util.List;

/**
 * 프로비저닝 개시 판정 결과. 사유는 미할당, 메인보드, BIOS 설정, 네트워크 순이다.
 *
 * @param reasons           개시를 막는 사유(빈 목록이면 열림)
 * @param verificationStart 미검증 보드를 최고 관리자가 검증 개시로 넘기는 경우. 화면은 경고 한 줄과 확인 창을 단다
 */
public record StartBlockVerdict(List<String> reasons, boolean verificationStart) {

    public boolean blocked() {
        return !reasons.isEmpty();
    }
}
