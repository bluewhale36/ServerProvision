package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static com.example.serverprovision.execution.collection.engine.step.CollectionStepFixtures.TARGET;
import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.awaitingReturn;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 6 행. 서버가 부팅해 온 뒤 BMC 에서 버전을 읽어 견준다. 읽지 못하거나 다르면 유예 동안 다시 읽는다. */
class VerifyCollectionStepTest {

    /** 굽기를 마친 때는 T0 + 2 분이다. */
    private static final LocalDateTime FLASHED = T0.plusMinutes(2);
    private static final LocalDateTime BOOTED = T0.plusMinutes(5);

    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final VerifyCollectionStep step = new VerifyCollectionStep(CollectionStepFixtures.timeouts());

    private final GuestServer server = server();
    private final BoardModel board = board();
    private final GuestServerDetail detail = CollectionStepFixtures.detail(server, board);
    private final BiosCollection collection = awaitingReturn(server, firmware(board));

    private void versionIs(String version) {
        given(provider.readVersion(TARGET, FirmwareAxis.BIOS)).willReturn(Optional.ofNullable(version));
    }

    private CollectionContext at(LocalDateTime now) {
        return CollectionStepFixtures.context(collection, detail, provider, now);
    }

    @Test
    @DisplayName("서버가 부팅해 오지 않았으면 버전을 읽지 않고 기다린다. 굽기 전의 부팅은 복귀로 치지 않는다")
    void waitsForTheServer() {
        step.execute(at(FLASHED.plusMinutes(1)));
        assertThat(collection.isRunning()).isTrue();

        server.touchBoot(FLASHED.minusMinutes(1));
        step.execute(at(FLASHED.plusMinutes(2)));
        assertThat(collection.isRunning()).isTrue();
        verify(provider, never()).readVersion(any(), any());
    }

    @Test
    @DisplayName("접촉 시각만 오른 것은 복귀가 아니다. 진단 환경의 주기 접촉이 접촉 시각을 올린다")
    void contactAloneIsNotAReturn() {
        server.touchSeen(BOOTED);

        step.execute(at(BOOTED.plusSeconds(10)));

        assertThat(collection.isRunning()).isTrue();
        verify(provider, never()).readVersion(any(), any());
    }

    @Test
    @DisplayName("복귀 시한까지 부팅해 오지 않으면 복귀 실패로 닫는다. 재시도할 수 있다")
    void returnTimeout() {
        step.execute(at(FLASHED.plusMinutes(21)));

        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.RETURN_TIMEOUT);
        assertThat(collection.isRetryable()).isTrue();
    }

    @Test
    @DisplayName("부팅해 온 뒤 읽은 버전이 구운 버전과 같으면 버전 확인 완료로 넘긴다. 닫지 않는다. 앞뒤 공백과 대소문자는 가리지 않는다")
    void verified() {
        server.touchBoot(BOOTED);
        versionIs(" f47 ");

        step.execute(at(BOOTED.plusSeconds(10)));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.VERIFIED);
        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.RUNNING);
        assertThat(collection.getVerifiedVersion()).isEqualTo(" f47 ");
    }

    @Test
    @DisplayName("버전이 다르면 유예 동안 다시 읽고, 유예가 지나도 다르면 버전 불일치로 닫는다. 잠기는 실패다")
    void mismatchAfterTheSettleTime() {
        server.touchBoot(BOOTED);
        versionIs("F46");

        step.execute(at(BOOTED.plusMinutes(1)));
        assertThat(collection.isRunning()).isTrue();

        step.execute(at(BOOTED.plusMinutes(4)));
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.VERSION_MISMATCH);
        assertThat(collection.getFailureDetail()).isEqualTo("구운 버전 F47, 읽은 버전 F46.");
        assertThat(collection.isLockedFailure()).isTrue();
    }

    @Test
    @DisplayName("유예 안에 맞는 버전이 읽히면 버전 확인 완료로 넘긴다. 굽기 직후의 BMC 가 옛 버전을 잠깐 답해도 닫지 않는다")
    void staleVersionThenMatch() {
        server.touchBoot(BOOTED);
        versionIs("F46");
        step.execute(at(BOOTED.plusMinutes(1)));

        versionIs("F47");
        step.execute(at(BOOTED.plusMinutes(2)));

        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.RUNNING);
    }

    @Test
    @DisplayName("버전을 읽지 못하면 유예 동안 다시 읽고, 유예가 지나면 재시도할 수 있는 실패로 닫는다")
    void unreadableAfterTheSettleTime() {
        server.touchBoot(BOOTED);
        versionIs(null);

        step.execute(at(BOOTED.plusMinutes(1)));
        assertThat(collection.isRunning()).isTrue();

        step.execute(at(BOOTED.plusMinutes(4)));
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.VERSION_UNREADABLE);
        assertThat(collection.isRetryable()).isTrue();
    }
}
