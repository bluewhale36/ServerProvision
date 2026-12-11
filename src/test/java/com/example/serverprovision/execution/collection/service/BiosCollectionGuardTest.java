package com.example.serverprovision.execution.collection.service;

import static com.example.serverprovision.support.BiosCollectionFixtures.needsReview;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.awaitingReturn;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashing;
import static com.example.serverprovision.support.BiosCollectionFixtures.requested;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 수집이 서버와 펌웨어의 조작을 막는 판정(plan 표 3). 재료는 그 서버의 가장 최근 수집 한 건이다. */
class BiosCollectionGuardTest {

    private static final String IN_PROGRESS = "BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
    private static final String LOCKED = "BIOS 자료 수집이 실패한 서버입니다. 서버를 회수한 뒤 다시 등록해야 합니다.";

    private final BiosCollectionRepository repository = mock(BiosCollectionRepository.class);
    private final BiosCollectionGuard guard = new BiosCollectionGuard(repository);
    private final GuestServer server = server();
    private final BoardBIOS bios = firmware(board());

    private void latestIs(BiosCollection collection) {
        given(repository.findFirstByGuestServer_IdOrderByIdDesc(server.getId())).willReturn(Optional.ofNullable(collection));
    }

    @Test
    @DisplayName("수집한 적이 없는 서버는 아무것도 막지 않는다")
    void noCollection() {
        latestIs(null);

        assertThat(guard.serverBlock(server.getId())).isEmpty();
        assertThat(guard.assignAndStartBlockReason(server.getId())).isEmpty();
        assertThat(guard.powerAndRecallBlockReason(server.getId())).isEmpty();
    }

    @Test
    @DisplayName("진행 중: 할당과 개시, 전원 조작과 회수를 모두 막는다")
    void inProgress() {
        latestIs(flashing(server, bios));

        assertThat(guard.serverBlock(server.getId())).contains(ServerCollectionBlock.IN_PROGRESS);
        assertThat(guard.assignAndStartBlockReason(server.getId())).contains(IN_PROGRESS);
        assertThat(guard.powerAndRecallBlockReason(server.getId())).contains(IN_PROGRESS);
    }

    @Test
    @DisplayName("전원을 되돌리는 중도 진행 중이다. 닫힐 때까지 막는다")
    void abortingIsStillInProgress() {
        BiosCollection aborting = flashing(server, bios);
        aborting.abort(BiosCollectionFailure.FLASH_REJECTED, null, T0);
        latestIs(aborting);

        assertThat(guard.powerAndRecallBlockReason(server.getId())).contains(IN_PROGRESS);
    }

    @Test
    @DisplayName("잠긴 실패: 할당과 개시는 막고 전원 조작과 회수는 열어 둔다. 회수가 출구다")
    void lockedByFailure() {
        BiosCollection failed = flashing(server, bios);
        failed.fail(BiosCollectionFailure.FLASH_UNSETTLED, null, T0);
        latestIs(failed);

        assertThat(guard.serverBlock(server.getId())).contains(ServerCollectionBlock.LOCKED_BY_FAILURE);
        assertThat(guard.assignAndStartBlockReason(server.getId())).contains(LOCKED);
        assertThat(guard.powerAndRecallBlockReason(server.getId())).isEmpty();
    }

    @Test
    @DisplayName("풀린 실패, 재시도할 수 있는 실패, 성공은 아무것도 막지 않는다")
    void closedWithoutLock() {
        BiosCollection released = requested(server, bios);
        released.fail(BiosCollectionFailure.BMC_UNREACHABLE, null, T0);
        latestIs(released);
        assertThat(guard.serverBlock(server.getId())).isEmpty();

        BiosCollection retryable = awaitingReturn(server, bios);
        retryable.fail(BiosCollectionFailure.RETURN_TIMEOUT, null, T0);
        latestIs(retryable);
        assertThat(guard.serverBlock(server.getId())).isEmpty();

        BiosCollection succeeded = awaitingReturn(server, bios);
        succeeded.markVerified("F47", T0);
        succeeded.markStored(T0);
        latestIs(succeeded);
        assertThat(guard.serverBlock(server.getId())).isEmpty();
    }

    @Test
    @DisplayName("펌웨어: 그 펌웨어로 진행 중인 수집이 있을 때만 쓰이는 중이다")
    void firmwareInUse() {
        given(repository.findByActiveBiosId(47L)).willReturn(Optional.of(flashing(server, bios)));
        given(repository.findByActiveBiosId(46L)).willReturn(Optional.empty());

        assertThat(guard.inUseReason(47L)).contains("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
        assertThat(guard.inUseReason(46L)).isEmpty();
    }

    @Test
    @DisplayName("'확인 필요' 로 닫힌 수집은 서버도 펌웨어도 막지 않는다. 실패가 아니고 승인된 자료를 그대로 뒀을 뿐이다")
    void needsReviewBlocksNothing() {
        latestIs(needsReview(server, bios));
        given(repository.findByActiveBiosId(47L)).willReturn(Optional.empty());

        assertThat(guard.serverBlock(server.getId())).isEmpty();
        assertThat(guard.powerAndRecallBlockReason(server.getId())).isEmpty();
        assertThat(guard.inUseReason(47L)).isEmpty();
    }

    @Test
    @DisplayName("메인보드: 하위 펌웨어 가운데 수집이 진행 중인 것이 있으면 휴지통 이동을 막는 사유를 낸다")
    void boardInUse() {
        given(repository.existsActiveOnBoard(5L)).willReturn(true);
        given(repository.existsActiveOnBoard(6L)).willReturn(false);

        assertThat(guard.boardInUseReason(5L))
                .contains("이 메인보드의 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
        assertThat(guard.boardInUseReason(6L)).isEmpty();
    }
}
