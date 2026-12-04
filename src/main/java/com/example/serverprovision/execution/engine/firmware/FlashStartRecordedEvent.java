package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.global.redfish.RedfishTarget;

import java.nio.file.Path;
import java.util.UUID;

/**
 * 굽기 시작 기록을 남겼다는 사실. 이 기록이 커밋된 뒤에 굽기 요청이 나간다. 요청에 쓸 것을 함께 든다.
 * 대상은 방금 신원을 확인한 그 BMC 다. 커밋 뒤에 다시 읽지 않고 실어 보내 같은 대상에 요청한다.
 *
 * @param historyId 방금 연 굽기 시작 기록
 * @param display   로그에 적을 펌웨어 표시
 */
public record FlashStartRecordedEvent(UUID historyId, UUID guestServerId, FirmwareAxis axis,
                                 FirmwareUpdateProvider provider, RedfishTarget target,
                                 Path imagePath, String display) {

    /** 대상에는 보드 시리얼이 들어 있다. 이 사건이 로그에 찍혀도 시리얼이 나가지 않게 식별에 쓸 것만 보인다. */
    @Override
    public String toString() {
        return "FlashStartRecordedEvent[" + guestServerId + ", " + axis + "]";
    }
}
