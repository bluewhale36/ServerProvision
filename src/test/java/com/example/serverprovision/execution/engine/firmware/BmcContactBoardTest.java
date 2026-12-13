package com.example.serverprovision.execution.engine.firmware;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BmcContactBoardTest {

    private static final LocalDateTime ANCHOR = LocalDateTime.of(2026, 12, 13, 14, 0);
    private static final LocalDateTime T = ANCHOR.plusSeconds(10);

    private final UUID server = UUID.randomUUID();
    private final BmcContactBoard board = new BmcContactBoard(new MockEnvironment());

    private BmcContactStatus status(LocalDateTime anchor, boolean rebootExpected, LocalDateTime now) {
        return board.statusOf(board.of(server).orElse(null), anchor, rebootExpected, now);
    }

    @Test
    @DisplayName("기록이 없으면 확인 전이다. 앱을 재기동한 직후가 그렇다")
    void noRecordIsUnknown() {
        assertThat(status(ANCHOR, false, T)).isEqualTo(BmcContactStatus.UNKNOWN);
    }

    @Test
    @DisplayName("닿지 못한 것이 두 번까지는 다시 시도 중이고 세 번째에 경고가 된다. 닿지 못하기 시작한 시각은 첫 실패의 것이다")
    void threeFailuresInOneWaitBecomeWarning() {
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T);
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusSeconds(13));
        assertThat(status(ANCHOR, false, T.plusSeconds(14))).isEqualTo(BmcContactStatus.RETRYING);

        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusSeconds(26));
        assertThat(status(ANCHOR, false, T.plusSeconds(27))).isEqualTo(BmcContactStatus.WARNING);
        assertThat(board.of(server).orElseThrow().unreachableSince()).isEqualTo(T);
        assertThat(board.of(server).orElseThrow().consecutiveFailures()).isEqualTo(3);
    }

    @Test
    @DisplayName("닿으면 연속 실패가 지워지고 닿은 시각이 남는다")
    void reachedClearsTheStreak() {
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T);
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusSeconds(13));
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusSeconds(26));
        board.record(server, BmcContactEffect.REACHED, ANCHOR, T.plusSeconds(39));

        assertThat(status(ANCHOR, false, T.plusSeconds(40))).isEqualTo(BmcContactStatus.REACHED);
        BmcContact contact = board.of(server).orElseThrow();
        assertThat(contact.lastReachedAt()).isEqualTo(T.plusSeconds(39));
        assertThat(contact.unreachableSince()).isNull();
    }

    @Test
    @DisplayName("대기가 바뀌면 앞 대기의 실패를 이어 세지 않는다. 시도 간격이 아무리 길어도 같은 대기면 이어 센다")
    void streakIsCutByTheWaitNotByTheGap() {
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T);
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusMinutes(10));
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusMinutes(20));
        assertThat(board.of(server).orElseThrow().consecutiveFailures()).isEqualTo(3);

        LocalDateTime retried = ANCHOR.plusMinutes(30);
        board.record(server, BmcContactEffect.UNREACHED, retried, retried.plusSeconds(5));
        BmcContact contact = board.of(server).orElseThrow();
        assertThat(contact.consecutiveFailures()).isEqualTo(1);
        assertThat(contact.unreachableSince()).isEqualTo(retried.plusSeconds(5));
    }

    @Test
    @DisplayName("다른 대기에서 적힌 기록은 지금 대기에서는 확인 전이다. 재시도 직후에 앞 시도의 경고가 보이지 않는다")
    void recordOfAnotherWaitIsUnknownForThisWait() {
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T);
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusSeconds(13));
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusSeconds(26));

        assertThat(status(ANCHOR.plusMinutes(30), false, ANCHOR.plusMinutes(30))).isEqualTo(BmcContactStatus.UNKNOWN);
    }

    @Test
    @DisplayName("대기가 바뀌어도 마지막으로 닿은 시각은 남는다")
    void lastReachedSurvivesANewWait() {
        board.record(server, BmcContactEffect.REACHED, ANCHOR, T);
        LocalDateTime next = ANCHOR.plusMinutes(5);
        board.record(server, BmcContactEffect.UNREACHED, next, next.plusSeconds(10));

        assertThat(board.of(server).orElseThrow().lastReachedAt()).isEqualTo(T);
    }

    @Test
    @DisplayName("BMC 를 구운 뒤의 침묵은 횟수가 아니라 여유 시간으로 본다. 여유 안에서는 여러 번 실패해도 다시 시도 중이다")
    void rebootSilenceUsesGraceNotCount() {
        for (int i = 0; i < 10; i++) {
            board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusSeconds(13L * i));
        }
        assertThat(status(ANCHOR, true, T.plusMinutes(4))).isEqualTo(BmcContactStatus.RETRYING);
        assertThat(status(ANCHOR, true, T.plusMinutes(5))).isEqualTo(BmcContactStatus.WARNING);
        assertThat(status(ANCHOR, false, T.plusMinutes(4))).isEqualTo(BmcContactStatus.WARNING);
    }

    @Test
    @DisplayName("접촉을 시도하지 않은 결과는 기록을 바꾸지 않는다")
    void noneLeavesTheRecordAlone() {
        board.record(server, BmcContactEffect.NONE, ANCHOR, T);
        assertThat(board.of(server)).isEmpty();

        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T);
        board.record(server, BmcContactEffect.NONE, ANCHOR, T.plusSeconds(13));
        assertThat(board.of(server).orElseThrow().consecutiveFailures()).isEqualTo(1);
    }

    @Test
    @DisplayName("회수한 서버의 기록은 지운다")
    void clearRemovesTheRecord() {
        board.record(server, BmcContactEffect.UNREACHED, ANCHOR, T);
        board.clear(server);
        assertThat(board.of(server)).isEmpty();
    }

    @Test
    @DisplayName("문턱과 여유 시간은 설정이 이긴다")
    void thresholdsComeFromConfiguration() {
        BmcContactBoard tuned = new BmcContactBoard(new MockEnvironment()
                .withProperty("provision.execution.bmc-contact.warn-after-failures", "2")
                .withProperty("provision.execution.bmc-contact.reboot-grace", "1m"));
        tuned.record(server, BmcContactEffect.UNREACHED, ANCHOR, T);
        tuned.record(server, BmcContactEffect.UNREACHED, ANCHOR, T.plusSeconds(13));
        BmcContact contact = tuned.of(server).orElseThrow();

        assertThat(tuned.statusOf(contact, ANCHOR, false, T.plusSeconds(14))).isEqualTo(BmcContactStatus.WARNING);
        assertThat(tuned.statusOf(contact, ANCHOR, true, T.plusSeconds(59))).isEqualTo(BmcContactStatus.RETRYING);
        assertThat(tuned.statusOf(contact, ANCHOR, true, T.plusSeconds(60))).isEqualTo(BmcContactStatus.WARNING);
    }

    @Test
    @DisplayName("신원 확인의 결과가 접촉에 남기는 것: 맞으면 닿음, 연결 실패만 닿지 못함, 시리얼 없음과 다른 장비의 답은 기록하지 않는다")
    void identityCheckMapsToContactEffect() {
        assertThat(IdentityCheck.matched().contactEffect()).isEqualTo(BmcContactEffect.REACHED);
        assertThat(IdentityCheck.mismatched().contactEffect()).isEqualTo(BmcContactEffect.NONE);
        assertThat(IdentityCheck.unreachable(IdentityFailure.NOT_CONNECTED).contactEffect()).isEqualTo(BmcContactEffect.UNREACHED);
        assertThat(IdentityCheck.unreachable(IdentityFailure.NO_EXPECTED_SERIAL).contactEffect()).isEqualTo(BmcContactEffect.NONE);
        assertThat(IdentityCheck.unreachable(IdentityFailure.RESPONDED_WITHOUT_IDENTITY).contactEffect()).isEqualTo(BmcContactEffect.REACHED);
        assertThat(IdentityCheck.of(BmcIdentity.UNREACHABLE).failure()).isEqualTo(IdentityFailure.NOT_CONNECTED);
        assertThat(FlashTaskState.UNREACHABLE.getContactEffect()).isEqualTo(BmcContactEffect.UNREACHED);
        assertThat(FlashTaskState.RUNNING.getContactEffect()).isEqualTo(BmcContactEffect.REACHED);
        assertThat(FlashTaskLookup.notConnected().contactEffect()).isEqualTo(BmcContactEffect.UNREACHED);
        assertThat(FlashTaskLookup.undetermined().contactEffect()).isEqualTo(BmcContactEffect.REACHED);
    }
}
