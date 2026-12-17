package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static com.example.serverprovision.execution.collection.engine.step.CollectionStepFixtures.TARGET;
import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashed;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 5 행. 굽기를 마친 서버의 전원을 켠다. 구운 뒤의 실패는 다시 기다릴 수 있다. */
class PowerOnCollectionStepTest {

    /** 굽기를 마친 때는 T0 + 2 분이다. 복귀 시한 20 분의 앞과 뒤. */
    private static final LocalDateTime SOON = T0.plusMinutes(2).plusSeconds(10);
    private static final LocalDateTime EXPIRED = T0.plusMinutes(23);

    private final BmcIdentityProbe identityProbe = mock(BmcIdentityProbe.class);
    private final RedfishPowerService powerService = mock(RedfishPowerService.class);
    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final PowerOnCollectionStep step = new PowerOnCollectionStep(
            new com.example.serverprovision.execution.collection.engine.CollectionIdentity(identityProbe), powerService,
            CollectionStepFixtures.timeouts());

    private final GuestServer server = server();
    private final BoardModel board = board();
    private final GuestServerDetail detail = CollectionStepFixtures.detail(server, board);
    private final BiosCollection collection = flashed(server, firmware(board));

    @BeforeEach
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
    @DisplayName("꺼져 있으면 전원을 넣고, 켜진 것이 확인되면 복귀 대기로 넘긴다")
    void powersOn() {
        powerIs(RedfishPowerState.OFF);
        given(powerService.powerOnAndVerify(TARGET)).willReturn(PowerControlResult.verified("전원을 켰습니다."));

        step.execute(at(SOON));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.AWAITING_RETURN);
        assertThat(collection.getPoweredOnAt()).isEqualTo(SOON);
    }

    @Test
    @DisplayName("이미 켜져 있으면 전원을 넣지 않고 복귀 대기로 넘긴다. 재시도한 수집이 이 길을 탄다")
    void alreadyOn() {
        powerIs(RedfishPowerState.ON);

        step.execute(at(SOON));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.AWAITING_RETURN);
        verify(powerService, never()).powerOnAndVerify(any());
    }

    @Test
    @DisplayName("BMC 를 확인하지 못하면 시한 안에서는 기다리고, 시한이 지나면 재시도할 수 있는 실패로 닫는다")
    void identityNotConfirmed() {
        identityIs(BmcIdentity.UNREACHABLE);

        step.execute(at(SOON));
        assertThat(collection.isRunning()).isTrue();
        verify(powerService, never()).powerState(any());

        step.execute(at(EXPIRED));
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.BMC_UNREACHABLE_AFTER_FLASH);
        assertThat(collection.isRetryable()).isTrue();
    }

    @Test
    @DisplayName("전원이 켜지지 않으면 시한 안에서는 다음 주기에 다시 하고, 시한이 지나면 복귀 실패로 닫는다")
    void powerOnFails() {
        powerIs(RedfishPowerState.OFF);
        given(powerService.powerOnAndVerify(TARGET))
                .willReturn(PowerControlResult.failed(RedfishPowerState.OFF, "전원이 켜지지 않았습니다."));

        step.execute(at(SOON));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.FLASHED);

        step.execute(at(EXPIRED));
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.RETURN_TIMEOUT);
        assertThat(collection.getFailureDetail()).isEqualTo("전원이 켜지지 않았습니다.");
    }
}
