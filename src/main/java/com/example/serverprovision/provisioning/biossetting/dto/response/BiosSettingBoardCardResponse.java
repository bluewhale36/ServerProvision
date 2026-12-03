package com.example.serverprovision.provisioning.biossetting.dto.response;

/**
 * 템플릿 작성의 메인보드 카드.
 *
 * <p>{@code catalogAvailable} 은 그 메인보드에 기준으로 고를 수 있는 BIOS 펌웨어가 하나라도 있는가다. false 면 카드를 비활성으로 둔다.
 * 판정은 기준 펌웨어 선택 화면의 행, 작성 가드와 같은 {@code BiosTemplateFirmwarePolicy.eligibilityBlock} 이다.</p>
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
