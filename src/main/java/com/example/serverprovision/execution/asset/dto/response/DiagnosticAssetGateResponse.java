package com.example.serverprovision.execution.asset.dto.response;

/**
 * 진단 자산 상세에서 교체와 되돌리기를 막는 사유. 등급 사유가 서빙 비활성보다 먼저다.
 *
 * @param deniedReason       등급이 모자라 못 하는 사유. 화면 맨 위 판이 한 번 말한다. 할 수 있으면 null
 * @param replaceBlockReason 교체 버튼의 비활성 사유. null 이면 누를 수 있다
 * @param rollbackBlocked    되돌리기 버튼을 막는가
 * @param rollbackHint       이력 표 위에 한 번 말하는 서빙 사유. 등급 사유는 맨 위 판이 말하므로 그때는 null
 */
public record DiagnosticAssetGateResponse(String deniedReason, String replaceBlockReason, boolean rollbackBlocked, String rollbackHint) {

    /** 막는 사유가 없다. 교체 대상이 아닌 자산의 상세도 이 값을 쓴다. */
    public static DiagnosticAssetGateResponse none() {
        return new DiagnosticAssetGateResponse(null, null, false, null);
    }
}
