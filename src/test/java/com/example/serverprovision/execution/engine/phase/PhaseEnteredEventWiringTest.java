package com.example.serverprovision.execution.engine.phase;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 커서를 옮기는 쪽이 낸 진입 사실이 실제 컨테이너에서 등록소를 거쳐 그 단계의 실행기에 닿는 것을 고정한다.
 * 두 쪽을 따로 본 단위 테스트는 둘 사이의 연결이 빠져도 통과한다.
 */
@SpringJUnitConfig
class PhaseEnteredEventWiringTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 17, 17, 0);

    @Configuration
    @Import({PhaseCursorAdvancer.class, PhaseExecutorRegistry.class})
    static class Beans {

        @Bean
        OwnedPhasesProvider ownedPhasesProvider() {
            return guestId -> Set.of(ProvisioningPhase.FIRMWARE_UPDATING);
        }

        @Bean
        ProvisioningPhaseExecutor firmwareExecutor() {
            ProvisioningPhaseExecutor executor = mock(ProvisioningPhaseExecutor.class);
            given(executor.phase()).willReturn(ProvisioningPhase.FIRMWARE_UPDATING);
            return executor;
        }
    }

    @Autowired PhaseCursorAdvancer advancer;
    @Autowired ProvisioningPhaseExecutor firmwareExecutor;

    @Test
    @DisplayName("진단이 끝나 펌웨어 업데이트 단계로 넘어가면, 돌아오기 전에 그 단계의 실행기가 진입을 통보받는다")
    void advancingNotifiesTheEnteredPhaseExecutor() {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(ProvisioningPhaseStep.INFORMATION_COLLECTING).startedAt(T).lastTransitionAt(T).build();

        advancer.advanceOrComplete(progress, server.getId(), T.plusMinutes(1));

        verify(firmwareExecutor).onEntered(server, progress, T.plusMinutes(1));
    }
}
