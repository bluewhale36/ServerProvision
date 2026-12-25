package com.example.serverprovision.execution.engine.boot;

import com.example.serverprovision.execution.engine.phase.PhaseExecutorRegistry;
import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;


/**
 * {@code /boot} 응답 판정(E1-0b) — dispatch 매트릭스 v1 의 SSOT. 판정 순서가 곧 우선순위이며
 * GuestServerStatus.derive 진리표(회수 &gt; 실패 &gt; 종단 &gt; 개시)와 정렬을 맞춘다 —
 * "배지가 말하는 것 = 게스트가 받는 것". 상태를 일절 바꾸지 않는 읽기 전용 판정(DEC-2)이다.
 *
 * <p>신규 phase 의 행 추가는 이 클래스의 분기 증식이 아니라 {@link ProvisioningPhaseExecutor}
 * 빈 등록(7행 HOLD → 8행 위임 자동 전환)이다. 반환은 {@link BootDispatch} — 8행 위임에서만 실행기를
 * 함께 싣고, 착수 훅은 호출자(BootService)가 건다(E4-1-a-3 D-1).</p>
 */
@Component
@RequiredArgsConstructor
public class BootScriptDispatcher {

    private final PhaseExecutorRegistry phaseExecutorRegistry;

    /**
     * 등록(멱등)이 끝난 게스트에 대한 응답 스크립트. (매트릭스 1행 "미등록 → 등록" 은 호출 전에
     * {@code GuestServerRegistrationService} 가 이미 수행 — 여기 도달 시점엔 항상 등록돼 있다.)
     */
    public BootDispatch dispatch(GuestServer server, ProvisioningProgress progress,
                                 PhaseReadiness readiness, String reentryUrl) {
        if (server.getDecommissionedAt() != null) {                       // 2행
            // U6 이후 정상 경로에서 도달 불가 — 등록 멱등이 활성 행만 돌려주므로 회수 행이 dispatch 에
            // 들어올 일이 없다(같은 UUID 새 부팅 = 신규 등록). 비정상 경로 안전망으로만 남긴다.
            return BootDispatch.plain(IpxeScripts.decommissioned(reentryUrl));
        }
        if (progress.isFailed()) {                                        // 3행 — 실패 지점 = 커서(ES-2 D-5)
            // OS 설치 뒤 단계(OS 설정)에서 실패했으면 OS 는 이미 깔려 있다. 대기 루프를 주면 네트워크 우선 부팅 서버가
            // 설치된 OS 로 뜨지 못하므로 4행처럼 로컬 부팅으로 넘긴다. 실패 사실은 화면과 원장에 남아 있다.
            boolean osInstalled = progress.currentPhase() != null && progress.currentPhase().isAfterOsInstall();
            return BootDispatch.plain(osInstalled
                    ? IpxeScripts.completedExit() : IpxeScripts.failed(progress.getCurrentStep(), reentryUrl));
        }
        if (progress.isCompleted()) {                                     // 4행 — E1-2 이분(로드맵 D3)
            // OS 미설치 베어메탈에 exit(로컬 부팅 폴스루)는 부팅 실패 루프다. 완주 커서는 "마지막
            // 보유 phase"(DEC-25)이므로, OS 설치까지 갔던 서버만 exit — 그 전(진단만 완주 = 입고 검수)은
            // 대기 폴링을 유지한다(U3 할당이 생기면 이 폴링이 재개 트리거).
            // 진단 뒤 단계에서 완주했으면 OS 설치가 없는 정의서를 끝낸 것이다(HF64). 입고 검수 문장을 주지 않는다.
            ProvisioningPhase phase = progress.currentPhase();
            boolean osInstalled = phase != null && phase.ordinal() >= ProvisioningPhase.OS_INSTALLING.ordinal();
            boolean assignmentDone = phase != null && phase.isAfterDiagnosis();
            return BootDispatch.plain(osInstalled ? IpxeScripts.completedExit()
                    : assignmentDone ? IpxeScripts.completedWithoutOs(reentryUrl) : IpxeScripts.awaitingIntake(reentryUrl));
        }
        // 옛 5행(미개시 → 개시 대기 스크립트)은 R13 으로 소멸 — 진단 phase 는 개시 없이 자동 진행하고,
        // 미개시 커서는 도메인 가드(positionAt · advanceToEntry)에 의해 진단 phase 를 벗어날 수 없으므로
        // 아래 위임이 곧 자동 진행이다. 개시 대기는 게스트가 진단 리눅스 안에서 WAIT 지시로 상주한다.
        if (progress.isHolding()) {                                       // 5행 — 자원 결손 대기(E2-1-b)
            // 진입 게이트가 이미 대기로 들여보낸 상태다. 여기서는 그 사실을 게스트에게 알리기만 한다 —
            // 재료가 돌아오면 다음 폴링에서 게이트가 대기를 풀고 이 행을 지나친다.
            return BootDispatch.plain(IpxeScripts.shortageHold(readiness.wire(), reentryUrl));
        }
        // 커서의 phase 파생이 곧 부팅 목표(ES-2 D-1) — 커서가 항상 "도달했거나 향하는 목표 step" 을
        // 가리키므로(등록 seed 부터 DIAGNOSTIC_BOOTING), 옛 bootTargetPhase 의 BOOTSTRAPPING 특례가
        // 필요 없어졌다(E1-0b 스모크가 발견했던 영구 HOLD 문제의 원인 자체가 소멸).
        ProvisioningPhase target = progress.currentPhase();
        return phaseExecutorRegistry.find(target)                         // 7행 HOLD / 8행 위임
                .map(executor -> BootDispatch.delegated(executor.bootScript(server, progress, reentryUrl), executor))
                .orElseGet(() -> BootDispatch.plain(IpxeScripts.hold(target, reentryUrl)));
    }
}
