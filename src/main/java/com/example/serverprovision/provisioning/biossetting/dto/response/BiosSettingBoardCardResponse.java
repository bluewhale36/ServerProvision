package com.example.serverprovision.provisioning.biossetting.dto.response;

/**
 * 템플릿 작성 랜딩의 보드 카드 — management 의 BoardModel 실데이터 기반(FK 전환).
 *
 * <p>{@code catalogAvailable} 은 그 보드에 승인된 BIOS 펌웨어와 그 자료가 있는가다. false 면 카드를 비활성으로 두고,
 * 주소를 직접 넣은 진입은 편집 화면의 {@code BiosCatalogNotFoundException} 404 가 받는다. 둘은 같은 판정이다.</p>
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
