package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.global.redfish.RedfishTarget;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 결과를 모르는 굽기 요청 하나. 굽기 시작 기록은 남았는데 작업 경로가 적히지 않은 요청이다.
 *
 * @param provider   굽기 제공자. BMC 주소가 비어 제공자가 없으면 null 이다
 * @param startedAt  굽기 시작 기록을 남긴 시각. 접수 확인 창과 굽기 시한을 여기서부터 잰다
 * @param flashLimit 이 굽기의 굽기 시한
 */
public record FlashRequestInDoubt(FirmwareUpdateProvider provider, RedfishTarget target, UUID guestServerId,
                                  FirmwareAxis axis, LocalDateTime startedAt, Duration flashLimit,
                                  LocalDateTime now) {

    /** BMC 에서 진행 중인 갱신 Task 를 찾는다. 제공자가 없으면 물어볼 곳이 없어 판정 불가다. */
    public FlashTaskLookup lookUpActiveTask() {
        return provider == null ? FlashTaskLookup.undetermined() : provider.findActiveFlashTask(target);
    }

    /** 대상에는 보드 시리얼이 들어 있다. 로그에 찍혀도 시리얼이 나가지 않게 식별에 쓸 것만 보인다. */
    @Override
    public String toString() {
        return "FlashRequestInDoubt[" + guestServerId + ", " + axis + "]";
    }
}
