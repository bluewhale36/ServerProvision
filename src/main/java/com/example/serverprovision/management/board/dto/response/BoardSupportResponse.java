package com.example.serverprovision.management.board.dto.response;

/**
 * 메인보드 목록 셋째 칸의 '지원 상태' 행(S23-2-3). 지원이면 [미검증으로 되돌리기], 미검증이면 [지원으로 승인] 을 그린다.
 *
 * @param changedAt         마지막으로 바꾼 시각(화면 표기). 바꾼 적이 없으면 {@code null}
 * @param actionBlockReason 그 버튼을 막는 사유(권한이 먼저). 누를 수 있으면 {@code null}
 */
public record BoardSupportResponse(String statusLabel, boolean supported, String changedAt, String changedBy,
                                   String actionBlockReason) {

    public boolean canAct() {
        return actionBlockReason == null;
    }
}
