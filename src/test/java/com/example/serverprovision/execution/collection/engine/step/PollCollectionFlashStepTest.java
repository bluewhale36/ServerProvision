package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.FlashTaskState;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static com.example.serverprovision.execution.collection.engine.step.CollectionStepFixtures.TARGET;
import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashing;
import static com.example.serverprovision.support.BiosCollectionFixtures.requested;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 1 행. 굽는 중인 수집의 BMC 작업을 확인한다. 결과를 모르는 요청은 다시 보내지 않고 굽기 시한까지 기다린다. */
class PollCollectionFlashStepTest {

    private static final String TASK = "/redfish/v1/TaskService/TaskMonitors/14";
    /** 굽기 시작은 T0 + 20 초다. 시한 15 분의 앞과 뒤. */
    private static final LocalDateTime WITHIN = T0.plusMinutes(10);
    private static final LocalDateTime EXPIRED = T0.plusMinutes(16);

    private final FirmwareImageTokenRegistry tokenRegistry = mock(FirmwareImageTokenRegistry.class);
    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final PollCollectionFlashStep step = new PollCollectionFlashStep(CollectionStepFixtures.timeouts(), tokenRegistry);

    private final GuestServer server = server();
    private final BoardModel board = board();
    private final GuestServerDetail detail = CollectionStepFixtures.detail(server, board);
    private final BiosCollection collection = flashing(server, firmware(board));

    private CollectionContext at(LocalDateTime now) {
        return CollectionStepFixtures.context(collection, detail, provider, now);
    }

    @Test
    @DisplayName("굽는 중인 수집에만 맞는다")
    void matchesOnlyFlashing() {
        assertThat(step.matches(at(WITHIN))).isTrue();
        assertThat(step.matches(CollectionStepFixtures.context(requested(server, firmware(board)), detail, provider, WITHIN)))
                .isFalse();
    }

    @Test
    @DisplayName("작업 경로가 없으면 시한 안에서는 아무것도 하지 않는다. BMC 에 묻지도 다시 보내지도 않는다")
    void unsettledWaitsWithinTheLimit() {
        step.execute(at(WITHIN));

        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.FLASHING);
        verify(provider, never()).pollTask(any(), any());
        verify(provider, never()).startFlash(any(), any(), any());
    }

    @Test
    @DisplayName("작업 경로가 없는 채 굽기 시한이 지나면 결과 불명으로 닫는다. 잠기는 실패다")
    void unsettledClosesAfterTheLimit() {
        step.execute(at(EXPIRED));

        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_UNSETTLED);
        assertThat(collection.isLockedFailure()).isTrue();
        verify(tokenRegistry).revoke(server.getId(), FirmwareAxis.BIOS);
        verify(provider, never()).startFlash(any(), any(), any());
    }

    @Test
    @DisplayName("작업이 끝났으면 굽기 완료로 넘기고 이미지 토큰을 거둔다")
    void completed() {
        collection.assignFlashTask(TASK);
        given(provider.pollTask(TARGET, TASK)).willReturn(FlashTaskState.COMPLETED);

        step.execute(at(WITHIN));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.FLASHED);
        assertThat(collection.getFlashFinishedAt()).isEqualTo(WITHIN);
        assertThat(collection.getWaitSince()).isEqualTo(WITHIN);
        verify(tokenRegistry).revoke(server.getId(), FirmwareAxis.BIOS);
    }

    @Test
    @DisplayName("작업이 실패로 끝났으면 굽기 실패로 닫는다. 잠기는 실패다")
    void failed() {
        collection.assignFlashTask(TASK);
        given(provider.pollTask(TARGET, TASK)).willReturn(FlashTaskState.FAILED);

        step.execute(at(WITHIN));

        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_FAILED);
        assertThat(collection.isLockedFailure()).isTrue();
        verify(tokenRegistry).revoke(server.getId(), FirmwareAxis.BIOS);
    }

    @Test
    @DisplayName("작업이 진행 중이면 시한 안에서는 기다리고, 시한이 지나면 굽기 시한 초과로 닫는다")
    void runningThenTimeout() {
        collection.assignFlashTask(TASK);
        given(provider.pollTask(TARGET, TASK)).willReturn(FlashTaskState.RUNNING);

        step.execute(at(WITHIN));
        assertThat(collection.isRunning()).isTrue();

        step.execute(at(EXPIRED));
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_TIMEOUT);
    }

    @Test
    @DisplayName("BMC 에 닿지 않으면 시한 안에서는 기다린다. 굽는 중의 BMC 는 한동안 답하지 않을 수 있다")
    void unreachableWaits() {
        collection.assignFlashTask(TASK);
        given(provider.pollTask(TARGET, TASK)).willReturn(FlashTaskState.UNREACHABLE);

        step.execute(at(WITHIN));

        assertThat(collection.isRunning()).isTrue();
        verify(tokenRegistry, never()).revoke(any(), any());
    }
}
