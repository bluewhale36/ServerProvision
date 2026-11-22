package com.example.serverprovision.provisioning.biossetting.dto.response;

/**
 * 템플릿 작성 랜딩의 보드 카드 — management 의 BoardModel 실데이터 기반(FK 전환).
 *
 * <p>{@code catalogAvailable} 은 해당 보드의 BIOS 자료(레지스트리 · 메뉴 자료) 보유 여부 —
 * false 면 카드 disabled + tooltip(UI 1차 차단), direct 진입은 편집기의
 * {@code BiosCatalogNotFoundException} 404 안전망이 받는다(같은 판정).</p>
 * <p>{@code supported} 는 보드 지원 상태(S23-2-3). 미검증 보드도 고를 수 있고 카드에 '미검증' 표지만 단다.</p>
 */
public record BiosSettingBoardCardResponse(
        Long boardModelId,
        String modelName,
        String vendor,
        boolean catalogAvailable,
        boolean supported
) {
}
