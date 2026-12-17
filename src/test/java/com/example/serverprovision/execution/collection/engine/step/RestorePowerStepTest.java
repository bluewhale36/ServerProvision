package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static com.example.serverprovision.execution.collection.engine.step.CollectionStepFixtures.TARGET;
import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashing;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 4 행. 굽지 않고 그만두는 수집의 전원을 되돌린 뒤 닫는다. 전원 명령은 BMC 신원이 맞을 때만 나간다. */
class RestorePowerStepTest {

    private static final LocalDateTime ABORTED = T0.plusSeconds(30);

    private final BmcIdentityProbe identityProbe = mock(BmcIdentityProbe.class);
    private final RedfishPowerService powerService = mock(RedfishPowerService.class);
    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final RestorePowerStep step = new RestorePowerStep(
            new com.example.serverprovision.execution.collection.engine.CollectionIdentity(identityProbe), powerService, CollectionStepFixtures.timeouts());

    private final GuestServer server = server();
    private final BoardModel board = board();
    private final GuestServerDetail detail = CollectionStepFixtures.detail(server, board);
    private final BiosCollection collection = aborting();

    private BiosCollection aborting() {
        BiosCollection opened = flashing(server, firmware(board));
        opened.abort(BiosCollectionFailure.FLASH_REJECTED, null, ABORTED);
        return opened;
    }

    @org.junit.jupiter.api.BeforeEach
    void matched() {
        identityIs(BmcIdentity.MATCHED);
    }

    private void identityIs(BmcIdentity identity) {
        given(identityProbe.probe(eq(provider), eq(TARGET), eq("BOARD-SERIAL"), eq(detail), any())).willReturn(identity);
    }

    private void powerIs(RedfishPowerState state) {
        given(powerService.powerState(TARGET)).willReturn(PowerControlResult.sent(state, "전원 상태"));
    }

    private CollectionContext at(LocalDateTime now) {
        return CollectionStepFixtures.context(collection, detail, provider, now);
    }

    @Test
    @DisplayName("전원이 이미 켜져 있으면 넣지 않고 적어 둔 실패로 닫는다")
    void alreadyOn() {
        powerIs(RedfishPowerState.ON);

        step.execute(at(ABORTED.plusSeconds(10)));

        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_REJECTED);
        assertThat(collection.getFailureDetail()).isNull();
        verify(powerService, never()).powerOnAndVerify(any());
    }

    @Test
    @DisplayName("꺼져 있으면 전원을 넣고, 켜진 것이 확인되면 닫는다")
    void powersOnThenCloses() {
        powerIs(RedfishPowerState.OFF);
        given(powerService.powerOnAndVerify(TARGET)).willReturn(PowerControlResult.verified("전원을 켰습니다."));

        step.execute(at(ABORTED.plusSeconds(10)));

        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        assertThat(collection.isLockedFailure()).isFalse();
    }

    @Test
    @DisplayName("켜지지 않으면 시한 안에서는 다음 주기에 다시 하고, 시한이 지나면 그 사실을 남기고 닫는다")
    void closesWithANoteWhenPowerCannotBeRestored() {
        powerIs(RedfishPowerState.OFF);
        given(powerService.powerOnAndVerify(TARGET))
                .willReturn(PowerControlResult.failed(RedfishPowerState.OFF, "BMC 가 답하지 않습니다."));

        step.execute(at(ABORTED.plusMinutes(1)));
        assertThat(collection.isRunning()).isTrue();

        step.execute(at(ABORTED.plusMinutes(21)));
        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_REJECTED);
        assertThat(collection.getFailureDetail()).isEqualTo("서버 전원을 다시 켜지 못했습니다. 전원을 직접 켜야 합니다.");
    }

    @Test
    @DisplayName("다른 장비가 답하면 그 BMC 로는 전원을 읽지도 넣지도 않고, 켜지 못한 사실을 남기고 곧바로 닫는다")
    void closesAtOnceWhenAnotherDeviceAnswers() {
        identityIs(BmcIdentity.MISMATCHED);

        step.execute(at(ABORTED.plusSeconds(10)));

        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_REJECTED);
        assertThat(collection.getFailureDetail()).isEqualTo("서버 전원을 다시 켜지 못했습니다. 전원을 직접 켜야 합니다.");
        verify(powerService, never()).powerState(any());
        verify(powerService, never()).powerOnAndVerify(any());
    }

    @Test
    @DisplayName("BMC 에 닿지 못하면 전원 명령을 보내지 않고 시한 안에서는 다음 주기에 다시 본다. 시한이 지나면 켜지 못한 사실을 남기고 닫는다")
    void waitsWithoutPowerCommandsWhenTheBmcIsUnreachable() {
        identityIs(BmcIdentity.UNREACHABLE);

        // 시한의 기점은 그만두기로 한 시각이다. 그 뒤 20 분의 바로 앞과 바로 뒤.
        step.execute(at(ABORTED.plusMinutes(20).minusSeconds(5)));
        assertThat(collection.isRunning()).isTrue();

        step.execute(at(ABORTED.plusMinutes(20).plusSeconds(5)));
        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        assertThat(collection.getFailureDetail()).isEqualTo("서버 전원을 다시 켜지 못했습니다. 전원을 직접 켜야 합니다.");
        verify(powerService, never()).powerState(any());
        verify(powerService, never()).powerOnAndVerify(any());
    }

    @Test
    @DisplayName("닿지 못하다가 다음 주기에 신원이 맞으면 그때 전원을 넣고 덧붙임 없이 닫는다")
    void restoresOnceTheBmcAnswersAgain() {
        identityIs(BmcIdentity.UNREACHABLE);
        step.execute(at(ABORTED.plusSeconds(10)));
        assertThat(collection.isRunning()).isTrue();

        identityIs(BmcIdentity.MATCHED);
        powerIs(RedfishPowerState.OFF);
        given(powerService.powerOnAndVerify(TARGET)).willReturn(PowerControlResult.verified("전원을 켰습니다."));
        step.execute(at(ABORTED.plusSeconds(20)));

        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_REJECTED);
        assertThat(collection.getFailureDetail()).isNull();
    }
}
