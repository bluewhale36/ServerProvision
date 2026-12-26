package com.example.serverprovision.execution.engine;

import com.example.serverprovision.execution.engine.boot.BootScriptDispatcher;
import com.example.serverprovision.execution.engine.phase.PhaseExecutorRegistry;
import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.engine.phase.ProvisioningPhaseExecutor;
import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E1-0b CP4 — dispatch 매트릭스 판정 순서(2~7행) 고정. 이 표가 바뀌면 게스트가 받는 스크립트
 * 계약이 바뀐 것이다. (1행 "미등록 → 등록" 은 BootService 이전 단계 — 등록 서비스 테스트 소관.)
 */
class BootScriptDispatcherTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 7, 18, 12, 0);
    private static final String Q = "/api/pxe/v1/boot?systemUUID=abc";   // S19-2 — 재진입 대상은 호출자(PxeBootUrls)가 만든 URL

    private final ProvisioningPhaseExecutor diagnoseExecutor = new ProvisioningPhaseExecutor() {
        @Override public ProvisioningPhase phase() { return ProvisioningPhase.DIAGNOSE_LINUX; }
        @Override public String bootScript(GuestServer s, ProvisioningProgress p, String q) {
            return "#!ipxe\nFAKE q=" + q;
        }
    };
    private final BootScriptDispatcher dispatcher =
            new BootScriptDispatcher(new PhaseExecutorRegistry(List.of(diagnoseExecutor)));

    /** 판정 결과의 스크립트만 — 위임 사실(delegated)은 별도 테스트가 본다(E4-1-a-3). */
    private String dispatch(GuestServer server, ProvisioningProgress progress, PhaseReadiness readiness, String q) {
        return dispatcher.dispatch(server, progress, readiness, q).script();
    }

    private GuestServer server(LocalDateTime decommissionedAt) {
        return GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID())
                .decommissionedAt(decommissionedAt).build();
    }

    private ProvisioningProgress.ProvisioningProgressBuilder progress() {
        return ProvisioningProgress.builder()
                .currentStep(ProvisioningPhaseStep.DIAGNOSTIC_BOOTING).lastTransitionAt(T);   // ES-2 seed 계약
    }

    @Test
    @DisplayName("우선순위 — 회수 > 실패 > 종단 > 미개시 (복합 상태에서 상위 행이 이긴다)")
    void priorityOrder() {
        // 회수 + 실패 → 회수가 이긴다 (derive 진리표와 동일 정렬)
        assertThat(dispatch(server(T),
progress().startedAt(T).failedAt(T).currentStep(ProvisioningPhaseStep.OS_INSTALLING).build(), PhaseReadiness.ready(), Q))
                .contains("decommissioned server");
        // 실패 + 종단은 표현 불가(상호배타) — 실패 vs 미개시: 실패가 이긴다. 실패 지점 = 커서(ES-2 D-5).
        assertThat(dispatch(server(null),
progress().failedAt(T).currentStep(ProvisioningPhaseStep.BIOS_UPDATING).build(), PhaseReadiness.ready(), Q))
                .contains("FAILED at BIOS_UPDATING")
                // HF10 — 실패 화면 앞의 운영자가 어느 서버인지 읽을 신원 줄(iPXE 변수는 게스트가 확장)
                .contains("this server: ip=${ip} mac=${mac} uuid=${uuid}");
    }

    @Test
    @DisplayName("4행 이분(E1-2) — 완주 + OS 설치 전(진단만 완주) → 입고 검수 대기 (exit 금지)")
    void completed_beforeOsInstall_awaitsIntake() {
        String script = dispatch(server(null),
progress().startedAt(T).currentStep(ProvisioningPhaseStep.INFORMATION_PERSISTING).completedAt(T).build(), PhaseReadiness.ready(), Q);
        assertThat(script)
                .contains("awaiting assignment")
                .contains("chain " + Q)
                .doesNotContain("exit");   // OS 없는 베어메탈에 exit = 부팅 실패 루프 (로드맵 D3)
    }

    @Test
    @DisplayName("HF64 진단 뒤 단계(RAID · 펌웨어)에서 완주 = OS 설치가 없는 정의서를 끝냄 → 완료 안내로 대기(입고 검수 문장 아님, exit 금지)")
    void completed_afterDiagnosisWithoutOs_saysComplete() {
        for (ProvisioningPhaseStep last : List.of(ProvisioningPhaseStep.RAID_APPLYING, ProvisioningPhaseStep.BMC_UPDATING)) {
            String script = dispatch(server(null),
                    progress().startedAt(T).currentStep(last).completedAt(T).build(), PhaseReadiness.ready(), Q);
            assertThat(script)
                    .contains("provisioning complete. no OS install in the definition")
                    .doesNotContain("intake hold")
                    .contains("chain " + Q)
                    .doesNotContain("exit");
        }
    }

    @Test
    @DisplayName("4행 이분(E1-2) — 완주 + OS 설치 이후 커서 → exit (로컬 부팅 폴스루)")
    void completed_afterOsInstall_exitsWithoutChain() {
        String script = dispatch(server(null),
progress().startedAt(T).currentStep(ProvisioningPhaseStep.OS_SETTING).completedAt(T).build(), PhaseReadiness.ready(), Q);
        assertThat(script).contains("exit").doesNotContain("chain");
    }

    @Test
    @DisplayName("교차 검증 CV-3 — OS 설치 뒤 단계(OS 설정)에서 실패한 서버는 설치된 OS 로 넘긴다(exit), OS 설치 단계 실패는 대기 루프")
    void failedAfterOsInstall_exits_failedAtOsInstall_waits() {
        String afterInstall = dispatch(server(null),
                progress().startedAt(T).failedAt(T).currentStep(ProvisioningPhaseStep.OS_SETTING).build(), PhaseReadiness.ready(), Q);
        assertThat(afterInstall).contains("exit").doesNotContain("chain").doesNotContain("FAILED");

        String atInstall = dispatch(server(null),
                progress().startedAt(T).failedAt(T).currentStep(ProvisioningPhaseStep.OS_INSTALLING).build(), PhaseReadiness.ready(), Q);
        assertThat(atInstall).contains("FAILED at OS_INSTALLING").contains("chain " + Q);
    }

    @Test
    @DisplayName("R13 — 미개시 + 진단 커서: 개시 게이트 없이 진단 실행기로 위임(자동 진행)")
    void notStarted_diagnosticCursor_autoProceeds() {
        // 옛 5행(waiting for provisioning start)이 사라지고, 미개시 게스트가 곧바로 진단 실행기의
        // 스크립트를 받는 것이 자동 진행의 증거다.
        String script = dispatch(server(null),
progress().build(), PhaseReadiness.ready(), Q);
        assertThat(script)
                .doesNotContain("waiting for provisioning start")
                .contains("FAKE q=" + Q);
    }

    @Test
    @DisplayName("6행 결손 대기(E2-1-b) — 게이트가 들여보낸 대기 상태를 사유와 함께 알린다")
    void holding_showsShortage() {
        ProvisioningProgress holding = progress().currentStep(ProvisioningPhaseStep.BIOS_UPDATING).build();
        holding.start(T);             // 개시 = 부팅 대기
        holding.holdForShortage(T);   // 게이트가 하는 일을 같은 통로로 재현

        String script = dispatch(server(null), holding,
                PhaseReadiness.of(ReadinessGrade.BLOCKED, List.of("BIOS — 무결성 표식이 없습니다"),
                        "BIOS=MARKER_MISSING"), Q);

        assertThat(script)
                .contains("waiting for resources: BIOS=MARKER_MISSING")
                .contains("chain " + Q);
    }

    @Test
    @DisplayName("우선순위 — 실패가 결손 대기보다 앞선다(시한 만료로 실패한 게스트는 실패 안내를 받는다)")
    void failed_beatsHolding() {
        ProvisioningProgress holdingThenFailed = progress().currentStep(ProvisioningPhaseStep.BIOS_UPDATING).build();
        holdingThenFailed.start(T);
        holdingThenFailed.holdForShortage(T);
        holdingThenFailed.markFailed(T);

        assertThat(dispatch(server(null), holdingThenFailed, PhaseReadiness.ready(), Q))
                .contains("FAILED at BIOS_UPDATING");
    }

    @Test
    @DisplayName("6행 HOLD — 실행기 미등록 phase 는 명시 대기 (silent 통과 금지)")
    void unregisteredPhase_holds() {
        String script = dispatch(server(null),
progress().startedAt(T).currentStep(ProvisioningPhaseStep.BIOS_UPDATING).build(), PhaseReadiness.ready(), Q);   // pre-position 커서
        assertThat(script).contains("FIRMWARE_UPDATING not implemented yet (HOLD)");
    }

    @Test
    @DisplayName("7행 위임 — 등록된 실행기의 bootScript 로 (쿼리 관통). seed 커서의 phase 파생이 곧 부팅 목표(ES-2)")
    void registeredPhase_delegates() {
        String script = dispatch(server(null),
progress().startedAt(T).build(), PhaseReadiness.ready(), Q);
        assertThat(script).contains("FAKE q=" + Q);
    }

    @Test
    @DisplayName("개시 + seed 커서 + 진단 실행기 미등록 — HOLD 는 진단 phase 를 안내한다 (옛 BOOTSTRAPPING 특례 소멸 회귀)")
    void seedCursor_withoutExecutor_holdsOnDiagnose() {
        BootScriptDispatcher empty = new BootScriptDispatcher(new PhaseExecutorRegistry(List.of()));
        String script = empty.dispatch(server(null),
progress().startedAt(T).build(), PhaseReadiness.ready(), Q).script();
        assertThat(script).contains("DIAGNOSE_LINUX not implemented yet (HOLD)");
    }

    @Test
    @DisplayName("E4-1-a-3 D-1 — 8행 위임에서만 delegated 가 채워진다 (착수 훅의 수신자)")
    void delegated_onlyOnExecutorRow() {
        var delegated = dispatcher.dispatch(server(null), progress().startedAt(T).build(), PhaseReadiness.ready(), Q);
        assertThat(delegated.delegated()).contains(diagnoseExecutor);

        var hold = dispatcher.dispatch(server(null),
                progress().startedAt(T).currentStep(ProvisioningPhaseStep.BIOS_UPDATING).build(), PhaseReadiness.ready(), Q);
        assertThat(hold.delegated()).isEmpty();   // 7행 HOLD
        var failed = dispatcher.dispatch(server(null),
                progress().failedAt(T).currentStep(ProvisioningPhaseStep.BIOS_UPDATING).build(), PhaseReadiness.ready(), Q);
        assertThat(failed.delegated()).isEmpty();  // 3행
        ProvisioningProgress holding = progress().currentStep(ProvisioningPhaseStep.OS_INSTALLING).build();
        holding.start(T);
        holding.holdForShortage(T);
        assertThat(dispatcher.dispatch(server(null), holding, PhaseReadiness.ready(), Q).delegated()).isEmpty();   // 5행
    }
}
