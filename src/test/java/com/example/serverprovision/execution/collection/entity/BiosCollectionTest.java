package com.example.serverprovision.execution.collection.entity;

import static com.example.serverprovision.support.BiosCollectionFixtures.verified;
import static com.example.serverprovision.support.BiosCollectionFixtures.needsReview;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.example.serverprovision.support.BiosCollectionFixtures.ADMIN_NAME;
import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.awaitingReturn;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashed;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashing;
import static com.example.serverprovision.support.BiosCollectionFixtures.requested;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 수집 기록의 전이. 단계는 정해진 순서로만 넘어가고, 닫힌 기록은 더 움직이지 않는다. */
class BiosCollectionTest {

    private final GuestServer server = server();
    private final BoardBIOS bios = firmware(board());

    @Test
    @DisplayName("요청: 요청으로 열리고 서버와 펌웨어의 진행 중 표지를 갖는다. 펌웨어의 이름과 버전을 그때 값으로 남긴다")
    void request() {
        BiosCollection collection = requested(server, bios);

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.REQUESTED);
        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.RUNNING);
        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getActiveServerId()).isEqualTo(server.getId());
        assertThat(collection.getActiveBiosId()).isEqualTo(bios.getId());
        assertThat(collection.getFirmwareName()).isEqualTo(bios.getName());
        assertThat(collection.getTargetVersion()).isEqualTo("F47");
        assertThat(collection.getRequestedBy()).isEqualTo(ADMIN_NAME);
        assertThat(collection.getStartedAt()).isEqualTo(T0);
        assertThat(collection.getWaitSince()).isEqualTo(T0);
    }

    @Test
    @DisplayName("성공까지의 길: 전원 차단, 굽기 시작, 작업 경로, 굽기 완료, 복귀 대기, 버전 확인, 자료 저장. 끝나면 진행 중 표지가 비고 성공으로 닫힌다")
    void happyPath() {
        BiosCollection collection = requested(server, bios);

        collection.markPoweredOff(T0.plusSeconds(10));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.POWERED_OFF);
        assertThat(collection.getWaitSince()).isEqualTo(T0.plusSeconds(10));

        collection.markFlashStarted(T0.plusSeconds(20));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.FLASHING);
        assertThat(collection.assignFlashTask("/task/14")).isTrue();

        collection.markFlashFinished(T0.plusMinutes(2));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.FLASHED);

        collection.markAwaitingReturn(T0.plusMinutes(2).plusSeconds(10));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.AWAITING_RETURN);
        // 복귀 시한의 기점은 굽기를 마친 때 그대로다.
        assertThat(collection.getWaitSince()).isEqualTo(T0.plusMinutes(2));

        collection.markVerified("F47", T0.plusMinutes(5));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.VERIFIED);
        assertThat(collection.getVerifiedVersion()).isEqualTo("F47");
        // 버전을 확인한 뒤에도 진행 중이다. 자료 받기의 시한은 이때부터 잰다.
        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getActiveServerId()).isNotNull();
        assertThat(collection.getWaitSince()).isEqualTo(T0.plusMinutes(5));

        collection.markStored(T0.plusMinutes(6));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.STORED);
        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.SUCCEEDED);
        assertThat(collection.getFinishedAt()).isEqualTo(T0.plusMinutes(6));
        assertThat(collection.getActiveServerId()).isNull();
        assertThat(collection.getActiveBiosId()).isNull();
        assertThat(collection.isRunning()).isFalse();
    }

    @Test
    @DisplayName("단계를 건너뛰는 전이는 거절한다")
    void outOfOrderTransitionIsRejected() {
        BiosCollection collection = requested(server, bios);

        assertThatThrownBy(() -> collection.markFlashStarted(T0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> collection.markFlashFinished(T0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> collection.markVerified("F47", T0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("작업 경로는 굽는 중이고 아직 없을 때 한 번만 적힌다")
    void taskPathIsAssignedOnce() {
        assertThat(requested(server, bios).assignFlashTask("/task/14")).isFalse();

        BiosCollection collection = flashing(server, bios);
        assertThat(collection.assignFlashTask("/task/14")).isTrue();
        assertThat(collection.assignFlashTask("/task/15")).isFalse();
        assertThat(collection.getFlashTaskPath()).isEqualTo("/task/14");
    }

    @Test
    @DisplayName("실패: 실패로 닫히고 진행 중 표지가 빈다. 닫힌 기록은 더 전이하지 않는다")
    void fail() {
        BiosCollection collection = flashing(server, bios);

        collection.fail(BiosCollectionFailure.FLASH_FAILED, "BMC 가 실패를 답했습니다", T0.plusMinutes(1));

        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_FAILED);
        assertThat(collection.getFailureDetail()).isEqualTo("BMC 가 실패를 답했습니다");
        assertThat(collection.getActiveServerId()).isNull();
        assertThat(collection.isLockedFailure()).isTrue();
        assertThat(collection.isRetryable()).isFalse();
        assertThatThrownBy(() -> collection.fail(BiosCollectionFailure.FLASH_TIMEOUT, null, T0))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> collection.markFlashFinished(T0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("굽지 않고 그만둘 때는 전원을 되돌리는 단계를 거친 뒤 닫힌다. 그동안은 진행 중이다")
    void abortThenClose() {
        BiosCollection collection = flashing(server, bios);

        collection.abort(BiosCollectionFailure.FLASH_REJECTED, null, T0.plusSeconds(30));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.ABORTING);
        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getActiveServerId()).isEqualTo(server.getId());
        assertThat(collection.getWaitSince()).isEqualTo(T0.plusSeconds(30));

        collection.closeAborted(null, T0.plusSeconds(50));
        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_REJECTED);
        assertThat(collection.isLockedFailure()).isFalse();
        assertThat(collection.getActiveServerId()).isNull();
    }

    @Test
    @DisplayName("전원을 되돌리지 못하고 닫을 때는 그 사실을 사유에 남긴다")
    void closeAbortedWithNote() {
        BiosCollection collection = flashing(server, bios);
        collection.abort(BiosCollectionFailure.FLASH_REJECTED, null, T0);

        collection.closeAborted("서버 전원을 다시 켜지 못했습니다.", T0.plusMinutes(20));

        assertThat(collection.getFailureDetail()).isEqualTo("서버 전원을 다시 켜지 못했습니다.");
    }

    @Test
    @DisplayName("재시도: 재시도할 수 있는 실패만 굽기 완료로 다시 열린다. 진행 중 표지가 돌아오고 시한의 기점이 새로 잡힌다")
    void reopenForRetry() {
        BiosCollection collection = awaitingReturn(server, bios);
        collection.fail(BiosCollectionFailure.RETURN_TIMEOUT, null, T0.plusMinutes(25));
        assertThat(collection.isRetryable()).isTrue();

        collection.reopenForRetry(T0.plusHours(1));

        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.FLASHED);
        assertThat(collection.getFailure()).isNull();
        assertThat(collection.getFinishedAt()).isNull();
        assertThat(collection.getRetryCount()).isEqualTo(1);
        assertThat(collection.getWaitSince()).isEqualTo(T0.plusHours(1));
        assertThat(collection.getActiveServerId()).isEqualTo(server.getId());
        assertThat(collection.getActiveBiosId()).isEqualTo(bios.getId());
        // 굽기를 마친 때는 그대로다. 서버가 돌아왔는지는 이 시각과 견준다.
        assertThat(collection.getFlashFinishedAt()).isEqualTo(T0.plusMinutes(2));
    }

    @Test
    @DisplayName("재시도할 수 없는 기록은 다시 열지 않는다: 진행 중, 성공, 잠긴 실패, 풀린 실패")
    void reopenRejected() {
        BiosCollection running = flashed(server, bios);
        assertThatThrownBy(() -> running.reopenForRetry(T0)).isInstanceOf(IllegalStateException.class);

        BiosCollection locked = flashing(server, bios);
        locked.fail(BiosCollectionFailure.FLASH_UNSETTLED, null, T0);
        assertThatThrownBy(() -> locked.reopenForRetry(T0)).isInstanceOf(IllegalStateException.class);

        BiosCollection released = requested(server, bios);
        released.fail(BiosCollectionFailure.BMC_UNREACHABLE, null, T0);
        assertThatThrownBy(() -> released.reopenForRetry(T0)).isInstanceOf(IllegalStateException.class);

        BiosCollection succeeded = awaitingReturn(server, bios);
        succeeded.markVerified("F47", T0);
        succeeded.markStored(T0);
        assertThatThrownBy(() -> succeeded.reopenForRetry(T0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("자료를 받지 못한 실패의 재시도는 버전 확인 완료로 다시 연다. 굽기 완료로 되돌아가지 않아 전원을 건드리지 않는다")
    void materialFailureReopensAtVerified() {
        BiosCollection collection = awaitingReturn(server, bios);
        collection.markVerified("F47", T0);
        collection.fail(BiosCollectionFailure.MATERIAL_FETCH_FAILED, null, T0.plusMinutes(4));
        assertThat(collection.isRetryable()).isTrue();
        assertThat(collection.isLockedFailure()).isFalse();

        collection.reopenForRetry(T0.plusMinutes(9));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.VERIFIED);
        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getRetryCount()).isEqualTo(1);
        assertThat(collection.getWaitSince()).isEqualTo(T0.plusMinutes(9));
        assertThat(collection.getActiveServerId()).isEqualTo(server.getId());
    }

    @Test
    @DisplayName("자료 저장으로 닫는 것은 버전 확인 완료 단계에서만 된다")
    void storedRequiresVerified() {
        assertThatThrownBy(() -> awaitingReturn(server, bios).markStored(T0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("확인 필요: 버전 확인 완료에서만 닫힌다. 실패가 아니고 잠그지 않으며, 문장에 무엇이 다른지가 이어 붙는다")
    void closeForReview() {
        BiosCollection collection = verified(server(), firmware(board()));

        collection.closeForReview("속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 2개가 있습니다.", T0.plusMinutes(11));

        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.NEEDS_REVIEW);
        assertThat(collection.isNeedsReview()).isTrue();
        assertThat(collection.isRunning()).isFalse();
        assertThat(collection.isLockedFailure()).isFalse();
        assertThat(collection.getFailure()).isNull();
        assertThat(collection.getFinishedAt()).isEqualTo(T0.plusMinutes(11));
        assertThat(collection.getActiveServerId()).isNull();
        assertThat(collection.getActiveBiosId()).isNull();
        assertThat(collection.closedSentence())
                .contains("BMC 에서 받은 BIOS 자료를 저장하지 않았습니다. 속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 2개가 있습니다.");

        assertThatThrownBy(() -> flashed(server(), firmware(board())).closeForReview("x", T0))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("확인 필요의 재시도: 버전 확인 완료로 다시 연다. 굽기와 전원의 단계로 돌아가지 않는다")
    void needsReviewReopensAtVerified() {
        BiosCollection collection = needsReview(server(), firmware(board()));
        assertThat(collection.isRetryable()).isTrue();

        collection.reopenForRetry(T0.plusMinutes(30));

        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.VERIFIED);
        assertThat(collection.getFailureDetail()).isNull();
        assertThat(collection.getWaitSince()).isEqualTo(T0.plusMinutes(30));
        assertThat(collection.getRetryCount()).isEqualTo(1);
        assertThat(collection.getActiveBiosId()).isEqualTo(47L);
        assertThat(collection.closedSentence()).isEmpty();
    }

    @Test
    @DisplayName("닫힌 까닭의 문장: 실패는 그 실패의 문장에 상세를 잇고, 성공과 진행 중은 비어 있다")
    void closedSentence() {
        BiosCollection failed = flashing(server(), firmware(board()));
        failed.fail(BiosCollectionFailure.FLASH_REJECTED, "BMC 응답 400.", T0.plusMinutes(1));
        assertThat(failed.closedSentence().orElseThrow())
                .isEqualTo(BiosCollectionFailure.FLASH_REJECTED.getMessage() + " BMC 응답 400.");

        assertThat(flashing(server(), firmware(board())).closedSentence()).isEmpty();
        BiosCollection stored = verified(server(), firmware(board()));
        stored.markStored(T0.plusMinutes(11));
        assertThat(stored.closedSentence()).isEmpty();
    }
}
