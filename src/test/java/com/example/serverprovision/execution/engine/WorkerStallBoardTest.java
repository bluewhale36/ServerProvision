package com.example.serverprovision.execution.engine;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 워커가 한 서버를 연달아 처리하지 못한 사실이 어떻게 쌓이고 언제 화면으로 신호가 나가는지 고정한다.
 * 실패한 주기에는 커밋이 없어 화면이 스스로 다시 그리지 않는다. 신호가 빠지면 열어 둔 화면은 경보를 보지 못한다.
 */
@ExtendWith(MockitoExtension.class)
class WorkerStallBoardTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 4, 16, 20, 0);
    private static final LocalDateTime STARTED = T.minusMinutes(10);

    @Mock ApplicationEventPublisher eventPublisher;

    private WorkerStallBoard board;
    private final UUID guest = UUID.randomUUID();
    private final ProvisioningProgress progress = progressOf(guest, STARTED);

    @BeforeEach
    void setUp() {
        board = new WorkerStallBoard(eventPublisher);
    }

    @Test
    @DisplayName("연달아 실패하면 횟수가 쌓이고 처음 실패한 때를 든다. 알릴 만큼이 되기 전에는 신호를 보내지 않는다")
    void failuresAccumulateQuietlyAtFirst() {
        board.failed(progress, T);
        board.failed(progress, T.plusSeconds(10));

        assertThat(board.of(guest)).hasValueSatisfying(stall -> {
            assertThat(stall.failures()).isEqualTo(2);
            assertThat(stall.since()).isEqualTo(T);
            assertThat(stall.persistent()).isFalse();
            assertThat(stall.sinceLastTransitionOf(progress)).isTrue();
        });
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("알릴 만큼 이어진 그때 화면으로 신호를 한 번 보낸다. 그 뒤의 실패마다 다시 보내지 않는다")
    void signalsOnceWhenTheStallBecomesPersistent() {
        for (int i = 0; i < WorkerStallBoard.PERSISTENT_AFTER + 2; i++) {
            board.failed(progress, T.plusSeconds(10L * i));
        }

        assertThat(board.of(guest).orElseThrow().persistent()).isTrue();
        assertThat(board.of(guest).orElseThrow().since()).isEqualTo(T);
        verify(eventPublisher, times(1)).publishEvent((Object) new GuestServerChangedEvent(guest));
    }

    @Test
    @DisplayName("한 주기가 끝까지 가면 적어 둔 실패를 지운다. 알리던 중이었으면 풀렸다는 신호를 보낸다")
    void recoveryClearsAndSignalsWhenItWasPersistent() {
        for (int i = 0; i < WorkerStallBoard.PERSISTENT_AFTER; i++) {
            board.failed(progress, T.plusSeconds(10L * i));
        }

        board.recovered(guest);

        assertThat(board.of(guest)).isEmpty();
        // 알릴 만큼이 된 때 한 번, 풀린 때 한 번이다.
        verify(eventPublisher, times(2)).publishEvent((Object) new GuestServerChangedEvent(guest));
    }

    @Test
    @DisplayName("알리기 전에 풀리면 신호를 보내지 않는다. 적어 둔 실패가 없는 서버도 같다")
    void quietRecoveryDoesNotSignal() {
        board.failed(progress, T);

        board.recovered(guest);
        board.recovered(UUID.randomUUID());

        assertThat(board.of(guest)).isEmpty();
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("서버마다 따로 센다. 풀린 뒤 다시 실패하면 처음부터 다시 센다")
    void countsPerServerAndStartsOverAfterRecovery() {
        UUID other = UUID.randomUUID();
        board.failed(progress, T);
        board.failed(progressOf(other, STARTED), T.plusSeconds(1));
        board.recovered(guest);
        board.failed(progress, T.plusMinutes(5));

        assertThat(board.of(guest).orElseThrow().failures()).isEqualTo(1);
        assertThat(board.of(guest).orElseThrow().since()).isEqualTo(T.plusMinutes(5));
        assertThat(board.of(other).orElseThrow().failures()).isEqualTo(1);
    }

    @Test
    @DisplayName("워커 밖에서 전이가 일어나면 앞의 실패를 이어 세지 않는다. 새 구간의 세 번째 실패에 다시 신호를 보낸다")
    void startsOverWhenTheProgressTransitionedOutsideTheWorker() {
        for (int i = 0; i < 4; i++) {
            board.failed(progress, T.plusSeconds(10L * i));
        }
        // 실패 처리 뒤 재시도처럼, 워커가 이 서버를 끝까지 돌린 적 없이 진행의 마지막 전이 시각만 바뀌었다.
        ProvisioningProgress retried = progressOf(guest, T.plusMinutes(5));

        // 전이만 바뀌고 새 실패가 없으면 남은 기록은 지금의 진행 것이 아니다.
        assertThat(board.of(guest).orElseThrow().sinceLastTransitionOf(retried)).isFalse();

        LocalDateTime firstAfterRetry = T.plusMinutes(6);
        board.failed(retried, firstAfterRetry);

        assertThat(board.of(guest)).hasValueSatisfying(stall -> {
            assertThat(stall.failures()).isEqualTo(1);
            assertThat(stall.since()).isEqualTo(firstAfterRetry);
            assertThat(stall.persistent()).isFalse();
            assertThat(stall.sinceLastTransitionOf(retried)).isTrue();
        });
        verify(eventPublisher, times(1)).publishEvent(any(Object.class));   // 앞 구간의 세 번째 실패 때 한 번

        board.failed(retried, firstAfterRetry.plusSeconds(10));
        board.failed(retried, firstAfterRetry.plusSeconds(20));

        assertThat(board.of(guest).orElseThrow().persistent()).isTrue();
        assertThat(board.of(guest).orElseThrow().since()).isEqualTo(firstAfterRetry);
        verify(eventPublisher, times(2)).publishEvent((Object) new GuestServerChangedEvent(guest));
    }

    private static ProvisioningProgress progressOf(UUID guestId, LocalDateTime lastTransitionAt) {
        GuestServer server = GuestServer.builder().id(guestId).systemUUID(UUID.randomUUID()).build();
        return ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(lastTransitionAt).build();
    }
}
