package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.WorkerStallBoard;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 굽기 워커는 한 대씩 따로 돌린다. 한 대의 주기가 실패하면 그 사실을 게시판에 적고 다음 대로 넘어간다. */
@ExtendWith(MockitoExtension.class)
class FirmwareFlashWorkerTest {

    @Mock ProvisioningProgressRepository repository;
    @Mock FirmwareFlashCycle cycle;
    @Mock WorkerStallBoard stalls;

    @Test
    @DisplayName("한 대의 주기가 실패해도 다음 대를 돈다. 실패는 게시판에 적고, 끝까지 간 주기는 적어 둔 실패를 지운다")
    void sweep_recordsFailureAndRecoveryPerServer() {
        UUID failing = UUID.randomUUID();
        UUID healthy = UUID.randomUUID();
        ProvisioningProgress failingProgress = progressOf(failing);
        given(repository.findAllByCurrentStepInAndFailedAtIsNullAndCompletedAtIsNull(
                eq(List.of(ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningPhaseStep.BMC_UPDATING))))
                .willReturn(List.of(failingProgress, progressOf(healthy)));
        willThrow(new IllegalStateException("기록을 쓰지 못했다")).given(cycle).advance(eq(failing), any());

        new FirmwareFlashWorker(repository, cycle, stalls).sweep();

        verify(cycle).advance(eq(healthy), any());
        // 실패는 그 진행과 함께 적는다. 게시판이 진행의 마지막 전이 시각으로 어느 시도의 실패인지 가른다.
        verify(stalls).failed(same(failingProgress), any());
        verify(stalls, never()).recovered(failing);
        verify(stalls).recovered(healthy);
        verify(stalls, times(1)).failed(any(), any());
    }

    private static ProvisioningProgress progressOf(UUID guestId) {
        GuestServer server = GuestServer.builder().id(guestId).systemUUID(UUID.randomUUID()).build();
        return ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).build();
    }
}
