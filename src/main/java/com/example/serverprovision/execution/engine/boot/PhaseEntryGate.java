package com.example.serverprovision.execution.engine.boot;

import com.example.serverprovision.execution.engine.phase.HoldTtlPolicy;
import com.example.serverprovision.execution.engine.phase.PhaseExecutorRegistry;
import com.example.serverprovision.execution.engine.phase.PhaseHaltCause;
import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningMotion;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * phase 진입 게이트(E2-1-b, 토론 D1 · D2) — 착수 전인 게스트에게 그 phase 의 재료가 온전한지 묻고,
 * 결손 사다리를 집행한다.
 *
 * <p>왜 dispatch 가 아니라 별도 게이트인가 — {@link BootScriptDispatcher} 는 "상태를 일절 바꾸지 않는
 * 읽기 전용 판정"(DEC-2)이고, 결손 대기 진입 · 해소 · 시한 만료 실패는 상태 전이다. 전이는 이 게이트가,
 * 그 상태의 표현은 dispatcher 가 나눠 갖는다.</p>
 *
 * <p>사다리(D1 4차 개정) — 진입 결손은 <b>대기</b>(자원이 돌아오면 다음 판정에서 저절로 재개),
 * 시한이 지나면 <b>실패 전환</b>(운영자 재시도로 회복 가능), 착수 후 결손은 실패(그 전이는 아예
 * 표현 불가 — {@link ProvisioningProgress#holdForShortage} 가 STEP_RUNNING 에서 거부한다).</p>
 *
 * <p>부르는 쪽은 둘이다. 게스트의 부팅 요청({@code BootService})과 펌웨어 업데이트 단계의 굽기 워커({@code SkipUnreadyStep})다.
 * 굽기는 서버가 어떤 상태든 BMC 로 하므로 그 단계의 대기는 게스트의 폴링에 묶지 않는다.
 * 두 쪽이 같은 순간에 같은 전이를 쓰면 늦게 커밋하는 쪽이 낙관 잠금으로 지고 다음 번에 다시 본다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PhaseEntryGate {

    private final PhaseExecutorRegistry phaseExecutorRegistry;
    private final ProvisioningHistoryRecorder provisioningHistoryRecorder;
    private final HoldTtlPolicy holdTtlPolicy;

    /**
     * 진입 판정 + 전이. 호출자(부팅 요청이나 굽기 워커)의 트랜잭션 안에서 돌아 전이가 그 호출과 같은 원자 단위로 커밋된다.
     * 부팅 응답만을 위한 일을 여기 넣지 않는다. 워커의 주기에서도 돈다.
     *
     * @return 지금 적용된 준비도 — 부팅 요청에서는 dispatcher 가 대기 스크립트의 사유로 쓴다.
     */
    public PhaseReadiness evaluate(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
        if (!isInExecutionWindow(server, progress)) {
            return PhaseReadiness.ready();          // 회수 · 미개시 · 실패 · 종단은 dispatch 상위 행이 받는다
        }
        if (progress.getMotion() == ProvisioningMotion.STEP_RUNNING) {
            return PhaseReadiness.ready();          // 착수한 게스트는 게이트 대상이 아니다(D1 — 그 결손은 실패 소관)
        }

        PhaseReadiness readiness = executorOf(progress)
                .map(executor -> executor.readiness(server, progress))
                .orElseGet(PhaseReadiness::ready);  // 실행기 미등록 phase 는 판정할 재료가 없다(dispatch 가 HOLD 안내)

        if (readiness.isBlocked()) {
            blockedPath(server, progress, readiness, now);
        } else if (progress.isHolding()) {
            progress.resumeFromHold(now);           // 재료가 돌아왔다 — 운영자 개입 없이 재개
            executorOf(progress).ifPresent(executor -> executor.onHoldReleased(server, progress, now));
            log.info("[gate] {} — 자원 결손 해소, 진입 재개 : step={}", server.getId(), progress.getCurrentStep());
        }
        return readiness;
    }

    /** 결손 경로 — 처음이면 대기 진입, 이미 대기 중이면 시한을 본다(해소는 위에서 이미 갈라졌다). */
    private void blockedPath(GuestServer server, ProvisioningProgress progress,
                             PhaseReadiness readiness, LocalDateTime now) {
        if (!progress.isHolding()) {
            progress.holdForShortage(now);
            executorOf(progress).ifPresent(executor -> executor.onHoldEntered(server, progress, now));
            log.info("[gate] {} — 자원 결손으로 대기 진입 : step={}, 사유={}",
                    server.getId(), progress.getCurrentStep(), readiness.wire());
            return;
        }
        if (!holdTtlPolicy.isExpired(progress.getLastTransitionAt(), now)) {
            return;                                  // 아직 시한 안 — 다음 판정에서 다시 본다
        }
        // 시한 만료 = 실패 전환(D1 4차 개정). 사유는 파생할 수 없으므로 사건 시점에 원장으로 남긴다.
        provisioningHistoryRecorder.recordInstant(server, progress.getCurrentStep(), ProvisioningStatus.FAILED,
                ProvisioningHistory.holdTtlMeta(readiness.wire(), holdTtlPolicy.ttl()), now);
        progress.markFailed(now);
        // 대기 전 확보한 설치 트리 등은 게스트가 보고하지 않으므로 실행기가 지금 거둔다(수동 실패 전환과 같은 훅).
        phaseExecutorRegistry.notifyHalted(server, progress, PhaseHaltCause.HOLD_EXPIRED, now);
        log.warn("[gate] {} — 자원 결손 대기 시한({}) 만료, 실패 전환 : step={}, 사유={}",
                server.getId(), holdTtlPolicy.ttl(), progress.getCurrentStep(), readiness.wire());
    }

    private java.util.Optional<com.example.serverprovision.execution.engine.phase.ProvisioningPhaseExecutor> executorOf(
            ProvisioningProgress progress) {
        return phaseExecutorRegistry.find(progress.currentPhase());
    }

    private boolean isInExecutionWindow(GuestServer server, ProvisioningProgress progress) {
        return server.getDecommissionedAt() == null
                && progress.isStarted() && !progress.isFailed() && !progress.isCompleted();
    }
}
