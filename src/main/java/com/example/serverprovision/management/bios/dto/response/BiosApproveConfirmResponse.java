package com.example.serverprovision.management.bios.dto.response;

import java.util.List;

/**
 * [승인] 을 누르면 뜨는 확인 창의 내용.
 *
 * @param blockReason   창을 여는 사이 상태가 바뀌어 승인할 수 없게 된 사유. 승인할 수 있으면 {@code null} 이고, 있으면 나머지는 비어 있다
 * @param targetWarning 승인하면 굽기 목표가 이 펌웨어로 바뀔 때의 문장. 바뀌지 않으면 {@code null}
 * @param targetNotice  승인해도 굽기 목표가 바뀌지 않을 때의 문장. 바뀌면 {@code null}
 * @param templates     그 메인보드의 템플릿 전부. 창의 문장은 조회 조건과 상관없이 이것으로 정한다
 * @param shownRows     조회 조건에 맞는 템플릿 줄. 창의 표가 그린다
 */
public record BiosApproveConfirmResponse(String boardName, String version, String blockReason, String targetWarning,
                                         String targetNotice, BiosApprovalTemplateImpactResponse templates,
                                         List<BiosApprovalTemplateImpactResponse.Row> shownRows) {

    public static BiosApproveConfirmResponse blocked(String boardName, String version, String blockReason) {
        return new BiosApproveConfirmResponse(boardName, version, blockReason, null, null,
                BiosApprovalTemplateImpactResponse.none(), List.of());
    }

    public boolean blocked() {
        return blockReason != null;
    }
}
