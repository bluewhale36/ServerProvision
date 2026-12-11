package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.collection.engine.step.CollectionStep;
import com.example.serverprovision.execution.collection.engine.step.CollectionStepRegistry;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.enums.DiscoveryStage;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashing;
import static com.example.serverprovision.support.BiosCollectionFixtures.requested;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 주기와 워커. 주기는 지금 단계에 맞는 행 하나만 실행하고, 워커는 한 건의 실패가 다른 건을 막지 않게 한다. */
class BiosCollectionCycleTest {

    private final BiosCollectionRepository repository = mock(BiosCollectionRepository.class);
    private final GuestServerDetailRepository detailRepository = mock(GuestServerDetailRepository.class);
    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final RecordingStep first = new RecordingStep(1, true);
    private final RecordingStep second = new RecordingStep(2, true);
    private final BiosCollectionCycle cycle = new BiosCollectionCycle(repository, detailRepository,
            List.of(provider), new CollectionStepRegistry(List.of(second, first)), events);

    private final GuestServer server = server();
    private final BoardModel board = board();

    private BiosCollection stored(Long id, BiosCollection collection) {
        given(repository.findById(id)).willReturn(Optional.of(collection));
        given(detailRepository.findByServerIdWithBoardModel(server.getId())).willReturn(Optional.of(
                GuestServerDetail.builder().id(UUID.randomUUID()).guestServer(server).boardModel(board)
                        .discoveryStage(DiscoveryStage.DIAGNOSTIC_ENRICHED).build()));
        given(provider.supports(any(), any())).willReturn(true);
        return collection;
    }

    @Test
    @DisplayName("주기는 순서가 앞선 행 하나만 실행하고 서버 변경을 알린다")
    void runsOnlyTheFirstMatchingStep() {
        stored(3L, requested(server, firmware(board)));

        cycle.advance(3L, T0);

        assertThat(first.executed).isEqualTo(1);
        assertThat(second.executed).isZero();
        assertThat(first.seen.now()).isEqualTo(T0);
        assertThat(first.seen.provider()).isSameAs(provider);
        verify(events).publishEvent(new GuestServerChangedEvent(server.getId()));
    }

    @Test
    @DisplayName("끝난 수집과 없는 수집은 건드리지 않는다")
    void skipsClosedAndMissing() {
        BiosCollection closed = flashing(server, firmware(board));
        closed.fail(BiosCollectionFailure.FLASH_FAILED, null, T0);
        stored(3L, closed);
        given(repository.findById(4L)).willReturn(Optional.empty());

        cycle.advance(3L, T0);
        cycle.advance(4L, T0);

        assertThat(first.executed).isZero();
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("워커는 진행 중인 수집마다 주기를 한 번 부른다. 한 건이 예외로 끝나도 다음 건으로 넘어간다")
    void workerIsolatesFailures() {
        BiosCollectionCycle mocked = mock(BiosCollectionCycle.class);
        given(repository.findIdsByOutcome(BiosCollectionOutcome.RUNNING)).willReturn(List.of(3L, 4L));
        willThrow(new IllegalStateException("BMC 응답 해석 실패")).given(mocked).advance(any(), any());
        BiosCollectionWorker worker = new BiosCollectionWorker(repository, mocked,
                Clock.fixed(T0.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault()));

        assertThatCode(worker::sweep).doesNotThrowAnyException();

        verify(mocked).advance(3L, T0);
        verify(mocked).advance(4L, T0);
    }

    /** 맞는지와 실행된 횟수만 적는 행. */
    private static final class RecordingStep implements CollectionStep {

        private final int order;
        private final boolean matches;
        private int executed;
        private CollectionContext seen;

        private RecordingStep(int order, boolean matches) {
            this.order = order;
            this.matches = matches;
        }

        @Override
        public int order() {
            return order;
        }

        @Override
        public boolean matches(CollectionContext context) {
            return matches;
        }

        @Override
        public void execute(CollectionContext context) {
            executed++;
            seen = context;
        }
    }
}
