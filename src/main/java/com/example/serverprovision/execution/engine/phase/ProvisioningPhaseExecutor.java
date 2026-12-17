package com.example.serverprovision.execution.engine.phase;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.AgentDirective;
import com.example.serverprovision.execution.enums.ProvisioningPhase;

import java.time.LocalDateTime;

/**
 * phase 실행기 SPI(E1-0b, DEC-6) — phase 판별자를 가진 Spring 빈을 {@link PhaseExecutorRegistry} 가
 * 기동 시 수집한다. 신규 phase 지원 = 분기 추가가 아니라 <b>빈 등록</b>(dispatch 매트릭스 7행 HOLD →
 * 8행 위임 자동 전환) — 조건분기 확장 금지의 이행.
 */
public interface ProvisioningPhaseExecutor {

    ProvisioningPhase phase();

    /**
     * 이 phase 에 진입한(또는 진행 중인) 게스트의 {@code /boot} 재진입에 줄 iPXE 스크립트.
     *
     * @param reentryUrl 게스트가 같은 신원으로 /boot 를 다시 묻는 chain 대상(S19-2 — PxeBootUrls.reentry 가 만든 절대 자격 URL)
     */
    String bootScript(GuestServer server, ProvisioningProgress progress, String reentryUrl);

    /**
     * 이 phase 의 step 종결 보고 소비(E1-2 신설 — DEC-6 이 예고한 "두 번째 실물" 시점의 확장).
     * {@code AgentReportService.closeStep} 이 최초 close(SUCCEEDED)에 성공한 뒤 <b>같은 트랜잭션</b>에서
     * 호출한다 — 수집 적재 · 완주 판정처럼 "보고를 받은 phase 가 할 일" 이 여기 실린다. 신규 phase 의
     * 소비 = 접수 서비스의 분기 추가가 아니라 이 훅 구현(조건분기 확장 금지의 이행). default no-op —
     * 소비할 것이 없는 실행기는 구현하지 않는다.
     */
    default void onStepClosed(GuestServer server, ProvisioningProgress progress, ProvisioningHistory step) {
    }

    /**
     * 이 phase 에 들어갈 준비가 됐는가(E2-1-b 신설 — 토론 D2). 게스트가 그 phase 로 부팅해 들어오는
     * 재진입 순간에 {@link PhaseEntryGate} 가 묻는다. 판정 지점이 소비에 가장 가까워 검증과 소비
     * 사이의 시간차가 최소이고, 결손이 풀리면 다음 폴링이 저절로 재개를 집어 든다.
     *
     * <p>default 는 "준비됨" — 정의서 payload 를 소비하지 않는 phase(진단)는 구현하지 않는다.
     * 신규 phase 의 검증 = 중앙 검증기의 분기 추가가 아니라 이 훅 구현이다.</p>
     */
    default PhaseReadiness readiness(GuestServer server, ProvisioningProgress progress) {
        return PhaseReadiness.ready();
    }

    /**
     * dispatcher 가 이 실행기의 {@link #bootScript} 를 내주기로 한 직후, 같은 트랜잭션에서 호출된다(E4-1-a-3 D-1).
     * 게스트가 보고할 수 없는 phase(WinPE)는 "스크립트를 내준 사실" 이 착수 신호라, 그 기록이 여기 실린다.
     * default no-op — 착수를 게스트 보고로 받는 phase 는 구현하지 않는다.
     */
    default void onBootScriptServed(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
    }

    /**
     * 이 phase 의 진행이 게스트 보고 없이 멈춘 직후(운영자 실패 전환 · 회수 · 결손 대기 시한 만료), 같은 트랜잭션에서
     * 호출된다. 게스트가 보고할 수 없는 phase 는 열린 원장 행과 발급 토큰을 서버가 닫아야 해서 그 뒷정리가 여기 실린다.
     * default no-op.
     */
    default void onHalted(GuestServer server, ProvisioningProgress progress, PhaseHaltCause cause, LocalDateTime now) {
    }

    /**
     * 이 phase 의 진입이 자원 결손으로 대기에 들어간 직후, 같은 트랜잭션에서 호출된다. 그 사실을 자기 원장에 남길 phase 가 구현한다.
     * 원장을 '그 세부 단계의 최신 행' 으로 판정하는 phase 는 구현하기 전에 그 판정이 사건 행을 읽지 않게 해야 한다. default no-op.
     */
    default void onHoldEntered(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
    }

    /** 자원이 돌아와 대기가 풀린 직후, 같은 트랜잭션에서 호출된다. default no-op. */
    default void onHoldReleased(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
    }

    /**
     * 커서가 이 phase 의 진입 자리로 옮겨진 직후, 같은 트랜잭션에서 호출된다. 진입 시각을 자기 원장에 남길 phase 가 구현한다.
     * 원장을 '그 세부 단계의 최신 행' 으로 판정하는 phase 는 구현하기 전에 그 판정이 사건 행을 읽지 않게 해야 한다. default no-op.
     */
    default void onEntered(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
    }

    /** 운영자의 재시도가 받아들여져 실패가 걷힌 직후, 같은 트랜잭션에서 호출된다. default no-op. */
    default void onRetried(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
    }

    /**
     * 운영자 재시도가 이 phase 의 커서를 어느 step 에 다시 세울지(HF15-2 · 실기 3호 F-8). 기본값은 실패 지점
     * 그대로다 — 대부분의 phase 는 실패한 step 을 다시 하면 된다. 재시도 전에 다시 채집해야 하는 phase(RAID 구성:
     * 계획이 인벤토리에서 나오므로 옛 인벤토리로 세운 계획은 잔여 볼륨을 모른다)만 진입 step 으로 되감는다.
     * 판정 지점은 {@code GuestServerCommandService.retry} 하나이고 phase 분기는 이 훅이 흡수한다.
     */
    default com.example.serverprovision.execution.enums.ProvisioningPhaseStep retryEntryStep(ProvisioningProgress progress) {
        return progress.getCurrentStep();
    }

    /**
     * 이 phase 커서의 게스트가 진단 리눅스에서 체크인 · 보고했을 때 내릴 지시(E3.5-1, D-2 다형화).
     * 기본값 REBOOT — 서버가 BMC 로 일하는 phase(펌웨어 갱신 · 설정)에서는 게스트가 진단 리눅스에
     * 있을 이유가 없으므로 떠나라는 답이다. 게스트가 그 안에서 일해야 하는 phase(진단 · RAID 구성)만
     * override 한다. 판정 진입점은 {@code AgentReportService} 하나이며 종단(REBOOT) · 실행기 미등록
     * phase(REBOOT) 는 그쪽 공통 규칙이다.
     */
    default AgentDirective directiveFor(GuestServer server, ProvisioningProgress progress) {
        return AgentDirective.REBOOT;
    }

    /**
     * {@code RAID_APPLY} 지시에 동봉할 집행 payload(E3.5-3) — 그 지시를 내는 실행기만 override 한다.
     * 기본 null(payload 없는 지시).
     */
    default com.example.serverprovision.execution.engine.raid.RaidApplyPayload raidApplyPayloadFor(
            GuestServer server, ProvisioningProgress progress) {
        return null;
    }
}
