package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.global.redfish.RedfishTarget;

import java.nio.file.Path;
import java.util.UUID;

/**
 * 수집의 굽기 시작이 기록됐다. 이 기록이 커밋된 뒤에 굽기 요청을 보내려고 낸다.
 * 요청을 먼저 보내면 기록이 저장되지 않았을 때 다음 주기가 같은 요청을 또 보낸다.
 */
public record CollectionFlashStartRecordedEvent(Long collectionId, UUID guestServerId,
                                                FirmwareUpdateProvider provider, RedfishTarget target,
                                                Path imagePath, String display) {

    @Override
    public String toString() {
        return "CollectionFlashStartRecordedEvent[" + guestServerId + ", " + collectionId + "]";
    }
}
