package com.example.serverprovision.execution.engine.firmware;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 한 서버의 BMC 접촉 기록.
 *
 * @param lastReachedAt       마지막으로 닿은 시각. 앱이 켜진 뒤 닿은 적이 없으면 null
 * @param waitAnchor          이 연속 실패를 세기 시작한 대기의 기점(진행의 마지막 전이 시각)
 * @param unreachableSince    그 대기에서 닿지 못하기 시작한 시각. 닿은 상태면 null
 * @param consecutiveFailures 그 대기에서의 연속 실패 횟수
 */
public record BmcContact(LocalDateTime lastReachedAt, LocalDateTime waitAnchor,
                         LocalDateTime unreachableSince, int consecutiveFailures) {

    /** 이 기록이 그 대기에서 적힌 것인가. 대기가 바뀌었으면 앞 대기의 실패를 이번 것으로 세지 않는다. */
    public boolean inWait(LocalDateTime anchor) {
        return Objects.equals(waitAnchor, anchor);
    }
}
