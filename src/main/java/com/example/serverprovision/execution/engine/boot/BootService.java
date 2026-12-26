package com.example.serverprovision.execution.engine.boot;

import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.dto.BootIPXEInfoRequest;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.GuestServerRegistrationService;
import com.example.serverprovision.execution.service.GuestRegistration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code /boot} 진입 orchestration(E1-0b) — 멱등 등록(+토큰 lazy 발급) 후 dispatch 판정까지를
 * 한 트랜잭션으로 잇는다. 컨트롤러가 repository 를 만지지 않게 하는 경계(레이어 규약)이자,
 * 등록과 판정 사이의 상태가 반드시 같은 스냅샷이 되게 하는 지점이다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BootService {

    private final GuestServerRegistrationService registrationService;
    private final ProvisioningProgressRepository provisioningProgressRepository;
    private final PhaseEntryGate phaseEntryGate;
    private final BootScriptDispatcher bootScriptDispatcher;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public String boot(BootIPXEInfoRequest request, String reentryUrl) {
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        GuestRegistration registration = registrationService.initialRegistry(request);
        GuestServer server = registration.server();
        server.touchBoot(now);   // 부팅 · 접촉 관찰 로그(E1-2 DEC-32 · HF15-1) — dispatch 판정 입력 아님, 설정 판독의 복귀 증거
        ProvisioningProgress progress = provisioningProgressRepository.findByGuestServer_Id(server.getId())
                .orElseThrow(() -> new IllegalStateException(
                        "provisioning_progress 1:1 불변 위반 — 등록 seed 누락. guestServerId=" + server.getId()));
        // 토큰 없이 등록된 옛 행에는 토큰을 채운다. OS 설치 보고까지 끝난 서버는 토큰을 없앤 것이므로 다시 발급하지 않는다(HF57).
        if (!progress.isPastOsInstallReport()) {
            server.issueTokenIfAbsent();
        }
        // 진입 판정 + 결손 사다리 집행(E2-1-b). 상태를 바꾸는 쪽은 게이트, 그 상태를 스크립트로
        // 표현하는 쪽은 dispatcher — 같은 트랜잭션 안이라 판정 · 전이 · 응답이 한 스냅샷이다.
        PhaseReadiness readiness = phaseEntryGate.evaluate(server, progress, now);
        // 실시간 스트림 신호(S7) — 등록·접촉 변화. AFTER_COMMIT 리스너가 커밋 확정 후에만 내보낸다.
        eventPublisher.publishEvent(new GuestServerChangedEvent(server.getId()));
        BootDispatch dispatch = bootScriptDispatcher.dispatch(server, progress, readiness, reentryUrl);
        // 무엇으로 답했는지를 게스트 콘솔에 찍히는 첫 안내 줄로 남긴다. 스크립트 본문은 적지 않는다(커널 인자에 게스트 토큰이 있다).
        // 완료 · 실패 커서는 마지막으로 머문 step 이라 상태를 함께 적는다(HF64, 완료 서버가 BMC_UPDATING 으로만 찍혔다).
        log.info("PXE 부팅 응답 : guest={} status={} step={} script={}", server.getId(),
                GuestServerStatus.derive(progress, server.getDecommissionedAt()), progress.getCurrentStep(),
                IpxeScripts.headline(dispatch.script()));
        // 착수 훅(E4-1-a-3 D-1) — 위임된 실행기만 받는다. 게스트가 보고할 수 없는 phase 는 "내준 사실" 이 착수 신호다.
        dispatch.delegated().ifPresent(executor -> executor.onBootScriptServed(server, progress, now));
        return registration.autoRegistered()
                .map(board -> IpxeScripts.withNotice(dispatch.script(), IpxeScripts.boardAutoRegisteredNotice(board.getModelName())))
                .orElse(dispatch.script());
    }
}
