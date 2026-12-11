package com.example.serverprovision.management.bios.dto.response;

/**
 * BIOS 펌웨어 목록 셋째 칸의 '승인' 행. 승인 상태면 [승인 취소], 미검증이면 [승인] 을 그린다.
 *
 * @param changedAt         마지막으로 바꾼 시각의 화면 표기. 바꾼 적이 없으면 {@code null}
 * @param actionBlockReason 그 버튼을 막는 사유. 등급이 먼저다. 누를 수 있으면 {@code null}
 */
public record BiosFirmwareApprovalResponse(String statusLabel, boolean approved, String changedAt, String changedBy,
                                           String actionBlockReason) {

    public boolean canAct() {
        return actionBlockReason == null;
    }
}
