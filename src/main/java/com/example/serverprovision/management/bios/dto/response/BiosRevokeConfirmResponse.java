package com.example.serverprovision.management.bios.dto.response;

import java.util.List;

/**
 * [승인 취소] 를 누르면 뜨는 확인 창의 내용.
 *
 * @param blockReason 창을 여는 사이 상태가 바뀌어 취소할 수 없게 된 사유. 취소할 수 있으면 {@code null}
 * @param warnings    승인을 취소하면 생기는 일. 해당하는 것만 든다. 비어 있으면 기대는 것이 없다
 */
public record BiosRevokeConfirmResponse(String boardName, String version, String blockReason, List<String> warnings) {

    public static BiosRevokeConfirmResponse blocked(String boardName, String version, String blockReason) {
        return new BiosRevokeConfirmResponse(boardName, version, blockReason, List.of());
    }

    public boolean blocked() {
        return blockReason != null;
    }
}
