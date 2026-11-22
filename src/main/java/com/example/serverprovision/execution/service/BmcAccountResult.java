package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.enums.BmcAccountOutcome;
import com.example.serverprovision.global.redfish.RedfishTarget;

/**
 * 표준화 결과와, 표준화가 BMC 주소를 읽은 그 시점의 대상이다(S23-2-4). BMC 주소가 없을 때만 대상이 비어 있다.
 */
public record BmcAccountResult(BmcAccountOutcome outcome, RedfishTarget target) {

    static BmcAccountResult skippedWithoutTarget() {
        return new BmcAccountResult(BmcAccountOutcome.SKIPPED, null);
    }
}
