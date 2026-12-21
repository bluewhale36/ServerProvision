package com.example.serverprovision.execution.engine;

import com.example.serverprovision.execution.engine.boot.BootScriptDispatcher;
import com.example.serverprovision.execution.service.GuestRegistration;
import com.example.serverprovision.execution.engine.boot.BootService;
import com.example.serverprovision.execution.dto.BootIPXEInfoRequest;
import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.GuestServerRegistrationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * S7 CP4 — {@link BootService} 단위 테스트. /boot 폴링의 등록·접촉 변화가 실시간 스트림 신호
 * ({@link GuestServerChangedEvent})로 발행되는지 검증한다 — 발행 누락은 "그 화면만 안 갱신되는"
 * 회귀(plan §6)라 커밋 경로마다 못 박는다.
 */
@ExtendWith(MockitoExtension.class)
class BootServiceTest {

    @Mock GuestServerRegistrationService registrationService;
    @Mock ProvisioningProgressRepository provisioningProgressRepository;
    @Mock BootScriptDispatcher bootScriptDispatcher;
    @Mock com.example.serverprovision.execution.engine.boot.PhaseEntryGate phaseEntryGate;   // E2-1-b — dispatch 직전 진입 판정
    @Mock ApplicationEventPublisher eventPublisher;
    @InjectMocks BootService service;

    private static final BootIPXEInfoRequest REQUEST = new BootIPXEInfoRequest(
            "52:54:00:aa:bb:cc", "10.0.2.15", UUID.randomUUID().toString(), "QEMU", "Standard PC");

    @Test
    @DisplayName("boot — dispatch 스크립트 반환 + 변화 신호(GuestServerChangedEvent) 발행")
    void boot_dispatches_andPublishesChangedSignal() {
        UUID id = UUID.randomUUID();
        GuestServer server = GuestServer.builder().id(id).systemUUID(UUID.randomUUID()).build();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .currentStep(com.example.serverprovision.execution.enums.ProvisioningPhaseStep.DIAGNOSTIC_BOOTING)
                .lastTransitionAt(LocalDateTime.now()).build();
        given(registrationService.initialRegistry(REQUEST)).willReturn(GuestRegistration.of(server));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));
        given(phaseEntryGate.evaluate(org.mockito.ArgumentMatchers.eq(server),
                org.mockito.ArgumentMatchers.eq(progress), org.mockito.ArgumentMatchers.any()))
                .willReturn(PhaseReadiness.ready());
        given(bootScriptDispatcher.dispatch(org.mockito.ArgumentMatchers.eq(server),
                org.mockito.ArgumentMatchers.eq(progress), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("/api/pxe/v1/boot?systemUUID=x"))).willReturn(   // S19-2 — 재진입 URL 은 컨트롤러가 만들어 넘긴다
                com.example.serverprovision.execution.engine.boot.BootDispatch.plain("#!ipxe\nsleep 30"));

        String script = service.boot(REQUEST, "/api/pxe/v1/boot?systemUUID=x");

        assertThat(script).isEqualTo("#!ipxe\nsleep 30");
        assertThat(server.getLastSeenAt()).isNotNull();   // 접촉 관찰 갱신(DEC-32)
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(id));
    }

    @Test
    @DisplayName("boot — progress seed 누락(1:1 불변 위반) → IllegalStateException, 신호 미발행")
    void boot_missingProgress_failsWithoutSignal() {
        UUID id = UUID.randomUUID();
        GuestServer server = GuestServer.builder().id(id).systemUUID(UUID.randomUUID()).build();
        given(registrationService.initialRegistry(REQUEST)).willReturn(GuestRegistration.of(server));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.boot(REQUEST, null))
                .isInstanceOf(IllegalStateException.class);
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    @DisplayName("E4-1-a-3 D-1 — 위임된 실행기에만 같은 트랜잭션에서 onBootScriptServed 훅을 건다")
    void boot_callsHookOnlyForDelegatedExecutor() {
        UUID id = UUID.randomUUID();
        GuestServer server = GuestServer.builder().id(id).systemUUID(UUID.randomUUID()).build();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .currentStep(com.example.serverprovision.execution.enums.ProvisioningPhaseStep.OS_INSTALLING)
                .lastTransitionAt(LocalDateTime.now()).build();
        var executor = org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.phase.ProvisioningPhaseExecutor.class);
        given(registrationService.initialRegistry(REQUEST)).willReturn(GuestRegistration.of(server));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));
        given(phaseEntryGate.evaluate(any(), any(), any())).willReturn(PhaseReadiness.ready());
        given(bootScriptDispatcher.dispatch(any(), any(), any(), any())).willReturn(
                com.example.serverprovision.execution.engine.boot.BootDispatch.delegated("#!ipxe\nkernel wimboot", executor));

        String script = service.boot(REQUEST, "systemUUID=x");

        assertThat(script).isEqualTo("#!ipxe\nkernel wimboot");
        verify(executor).onBootScriptServed(org.mockito.ArgumentMatchers.eq(server), org.mockito.ArgumentMatchers.eq(progress), any());
    }

    private String bootWith(GuestServer server, ProvisioningProgress progress) {
        given(registrationService.initialRegistry(REQUEST)).willReturn(GuestRegistration.of(server));
        given(provisioningProgressRepository.findByGuestServer_Id(server.getId())).willReturn(Optional.of(progress));
        given(phaseEntryGate.evaluate(org.mockito.ArgumentMatchers.eq(server),
                org.mockito.ArgumentMatchers.eq(progress), org.mockito.ArgumentMatchers.any()))
                .willReturn(PhaseReadiness.ready());
        given(bootScriptDispatcher.dispatch(org.mockito.ArgumentMatchers.eq(server),
                org.mockito.ArgumentMatchers.eq(progress), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString())).willReturn(
                com.example.serverprovision.execution.engine.boot.BootDispatch.plain("#!ipxe\nexit"));
        return service.boot(REQUEST, "/api/pxe/v1/boot?systemUUID=x");
    }

    @Test
    @DisplayName("HF57 boot — 토큰 없이 등록된 서버가 OS 설치 보고 전이면 토큰을 채운다")
    void boot_issuesTokenBeforeOsInstallReport() {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .currentStep(com.example.serverprovision.execution.enums.ProvisioningPhaseStep.DIAGNOSTIC_BOOTING)
                .lastTransitionAt(LocalDateTime.now()).build();

        bootWith(server, progress);

        assertThat(server.getGuestToken()).isNotNull();
    }

    @Test
    @DisplayName("HF57 boot — OS 설치 보고까지 끝난 서버는 토큰을 다시 발급하지 않는다")
    void boot_doesNotReissueTokenAfterOsInstallReport() {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .currentStep(com.example.serverprovision.execution.enums.ProvisioningPhaseStep.OS_INSTALLING)
                .lastTransitionAt(LocalDateTime.now()).startedAt(LocalDateTime.now()).build();
        progress.markCompleted(LocalDateTime.now());

        bootWith(server, progress);

        assertThat(server.getGuestToken()).isNull();
    }

    @Test
    @DisplayName("HF57 boot — OS 설정에서 실패한 서버도 OS 설치 보고를 지났으므로 토큰을 다시 발급하지 않는다")
    void boot_doesNotReissueTokenAfterOsSettingFailure() {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .currentStep(com.example.serverprovision.execution.enums.ProvisioningPhaseStep.OS_SETTING)
                .lastTransitionAt(LocalDateTime.now()).startedAt(LocalDateTime.now()).build();
        progress.markFailed(LocalDateTime.now());

        bootWith(server, progress);

        assertThat(server.getGuestToken()).isNull();
    }

    @Test
    @DisplayName("HF57 boot — 진단만 하고 완료된 서버는 OS 설치 보고를 지나지 않았으므로 토큰이 없으면 채운다")
    void boot_issuesTokenForDiagnosisOnlyCompletion() {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .currentStep(com.example.serverprovision.execution.enums.ProvisioningPhaseStep.DIAGNOSTIC_BOOTING)
                .lastTransitionAt(LocalDateTime.now()).startedAt(LocalDateTime.now()).build();
        progress.markCompleted(LocalDateTime.now());

        bootWith(server, progress);

        assertThat(server.getGuestToken()).isNotNull();
    }
}
