package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 결과를 모르는 굽기 요청을 주기마다 판정한다. 요청을 다시 보내지 않고 BMC 의 갱신 Task 와 이미지 내려받기 여부를 본다.
 * 확인되지 않은 것은 모두 기다리는 쪽으로 보낸다. 굽는 중일 수 있는 서버의 잠금을 풀지 않기 위해서다.
 * 굽기를 시작하지 않았다고 닫는 것은 접수 확인 창이 지났고, BMC 에 진행 중인 Task 가 없고,
 * BMC 가 이미지를 당겨 간 적이 없을 때뿐이다.
 */
@Component
@RequiredArgsConstructor
public class FlashRequestConfirmation {

    private final FlashTimeoutPolicy timeoutPolicy;
    private final FirmwareImageTokenRegistry tokenRegistry;

    public void judge(FlashRequestInDoubt request, FlashRequestVerdict verdict) {
        if (timeoutPolicy.isExpired(request.startedAt(), request.flashLimit(), request.now())) {
            verdict.unsettled();
            return;
        }
        FlashTaskLookup lookup = request.lookUpActiveTask();
        verdict.observed(lookup);
        Optional<String> active = lookup.activeTaskPath();
        if (active.isPresent()) {
            verdict.resumeWith(active.get());
            return;
        }
        // 마지막 조건은 토큰을 거두는 일까지 한 번에 한다. 그래서 앞의 두 조건이 참일 때만 묻는다.
        if (lookup.provesIdle() && confirmWindowPassed(request) && imageNeverPulledAndRevoked(request)) {
            verdict.notStarted();
            return;
        }
        verdict.keepWaiting();
    }

    /** BMC 가 늦게 답했다면 Task 와 이미지 내려받기가 요청보다 늦게 시작된다. 그 시간을 기다렸는가. */
    private boolean confirmWindowPassed(FlashRequestInDoubt request) {
        return timeoutPolicy.isExpired(request.startedAt(), timeoutPolicy.confirmWindow(), request.now());
    }

    /**
     * 이미지를 받지 않은 BMC 는 구울 수 없다. 당겨 간 적이 없으면 그 자리에서 토큰을 거둬 뒤늦은 요청도 막는다.
     * 앱이 재기동해 토큰의 기억이 없으면 이 증거가 없는 것으로 본다.
     */
    private boolean imageNeverPulledAndRevoked(FlashRequestInDoubt request) {
        return tokenRegistry.revokeIfNeverPulled(request.guestServerId(), request.axis());
    }
}
