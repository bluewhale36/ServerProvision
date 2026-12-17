package com.example.serverprovision.execution.engine.phase;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 단계 진입 사실은 그 단계의 실행기에만 전해진다. */
class PhaseExecutorRegistryEnteredTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 17, 16, 0);

    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    private final ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
            .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(T).build();

    private static ProvisioningPhaseExecutor executorOf(ProvisioningPhase phase) {
        ProvisioningPhaseExecutor executor = mock(ProvisioningPhaseExecutor.class);
        given(executor.phase()).willReturn(phase);
        return executor;
    }

    @Test
    @DisplayName("들어간 단계의 실행기에 그 서버와 진행, 진입 시각을 전한다. 다른 단계의 실행기는 부르지 않는다")
    void notifiesTheExecutorOfTheEnteredPhase() {
        ProvisioningPhaseExecutor firmware = executorOf(ProvisioningPhase.FIRMWARE_UPDATING);
        ProvisioningPhaseExecutor osInstall = executorOf(ProvisioningPhase.OS_INSTALLING);
        PhaseExecutorRegistry registry = new PhaseExecutorRegistry(List.of(firmware, osInstall));

        registry.notifyEntered(new PhaseEnteredEvent(progress, ProvisioningPhase.FIRMWARE_UPDATING, T));

        verify(firmware).onEntered(server, progress, T);
        verify(osInstall, never()).onEntered(any(), any(), any());
    }

    @Test
    @DisplayName("실행기가 없는 단계에 들어가면 아무 일도 없다")
    void noExecutor_nothingHappens() {
        ProvisioningPhaseExecutor firmware = executorOf(ProvisioningPhase.FIRMWARE_UPDATING);
        PhaseExecutorRegistry registry = new PhaseExecutorRegistry(List.of(firmware));

        registry.notifyEntered(new PhaseEnteredEvent(progress, ProvisioningPhase.RAID_CONFIGURATION, T));

        verify(firmware, never()).onEntered(any(), any(), any());
    }
}
