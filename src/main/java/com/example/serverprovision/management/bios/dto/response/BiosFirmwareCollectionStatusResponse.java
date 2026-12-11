package com.example.serverprovision.management.bios.dto.response;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 펌웨어 칸이 보일 BIOS 자료 수집의 상태.
 *
 * @param startBlockReason [BIOS 자료 수집] 을 막는 사유(비활성, 진행 중). 등급은 화면 위의 안내 띠가 말한다
 * @param inUseReason      진행 중인 수집이 휴지통 이동을 막는 사유. 서버의 가드와 같은 문장이다
 * @param shown            보일 수집 한 건. 진행 중인 것이 먼저고 없으면 가장 최근 것이다. 수집한 적이 없으면 null
 */
public record BiosFirmwareCollectionStatusResponse(String startBlockReason, String inUseReason, Shown shown) {

    /**
     * 보일 수집 한 건.
     *
     * @param note     실패나 '확인 필요' 의 문장. 없으면 null
     * @param nextStep '확인 필요' 뒤에 할 일. 없으면 null
     */
    public record Shown(String stageLabel, boolean running, boolean succeeded, boolean failed, boolean needsReview,
                        UUID guestServerId, String serverLabel, LocalDateTime at, String note, String nextStep) {
    }

    public boolean canStart() {
        return startBlockReason == null;
    }

    public boolean inUse() {
        return inUseReason != null;
    }
}
