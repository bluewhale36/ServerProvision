package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.collection.service.BiosCollectionEligibility;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.global.redfish.RedfishResetType;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static com.example.serverprovision.execution.collection.engine.step.CollectionStepFixtures.TARGET;
import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.requested;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 2 행. 요청된 수집을 시작한다. 여기서 그만두면 전원을 건드리기 전이라 곧바로 닫는다. */
class BeginCollectionStepTest {

    private static final LocalDateTime SOON = T0.plusSeconds(10);
    private static final LocalDateTime EXPIRED = T0.plusMinutes(21);

    private final BiosCollectionEligibility eligibility = mock(BiosCollectionEligibility.class);
    private final BmcIdentityProbe identityProbe = mock(BmcIdentityProbe.class);
    private final RedfishPowerService powerService = mock(RedfishPowerService.class);
    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final BeginCollectionStep step = new BeginCollectionStep(eligibility,
            new com.example.serverprovision.execution.collection.engine.CollectionIdentity(identityProbe), powerService,
            CollectionStepFixtures.timeouts());

    private final GuestServer server = server();
    private final BoardModel board = board();
    private final BoardBIOS bios = firmware(board);
    private final GuestServerDetail detail = CollectionStepFixtures.detail(server, board);
    private final BiosCollection collection = requested(server, bios);

    @BeforeEach
    void usableAndMatched() {
        given(eligibility.firmwareUsabilityBlock(server, bios)).willReturn(Optional.empty());
        identityIs(BmcIdentity.MATCHED);
    }

    private void identityIs(BmcIdentity identity) {
        given(identityProbe.probe(eq(provider), eq(TARGET), eq("BOARD-SERIAL"), eq(detail), any())).willReturn(identity);
    }

    private CollectionContext at(LocalDateTime now) {
        return CollectionStepFixtures.context(collection, detail, provider, now);
    }

    @Test
    @DisplayName("전원을 끄는 명령이 보내지면 전원 차단으로 넘긴다")
    void powerOffSent() {
        given(powerService.reset(TARGET, RedfishResetType.FORCE_OFF))
                .willReturn(PowerControlResult.sent(RedfishPowerState.ON, "전원 차단을 요청했습니다."));

        step.execute(at(SOON));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.POWERED_OFF);
        assertThat(collection.getPoweredOffAt()).isEqualTo(SOON);
    }

    @Test
    @DisplayName("펌웨어를 쓸 수 없게 됐으면 전원을 건드리지 않고 닫는다")
    void firmwareUnusable() {
        given(eligibility.firmwareUsabilityBlock(server, bios)).willReturn(Optional.of("비활성인 펌웨어입니다."));

        step.execute(at(SOON));

        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FIRMWARE_UNUSABLE);
        assertThat(collection.getFailureDetail()).isEqualTo("비활성인 펌웨어입니다.");
        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        verify(powerService, never()).reset(any(), any());
    }

    @Test
    @DisplayName("BMC 가 다른 장비이면 전원을 건드리지 않고 닫는다")
    void identityMismatch() {
        identityIs(BmcIdentity.MISMATCHED);

        step.execute(at(SOON));

        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.BMC_IDENTITY_MISMATCH);
        verify(powerService, never()).reset(any(), any());
    }

    @Test
    @DisplayName("BMC 에 닿지 않으면 시한 안에서는 기다리고, 시한이 지나면 닫는다")
    void unreachable() {
        identityIs(BmcIdentity.UNREACHABLE);

        step.execute(at(SOON));
        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.REQUESTED);

        step.execute(at(EXPIRED));
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.BMC_UNREACHABLE);
        verify(powerService, never()).reset(any(), any());
    }

    @Test
    @DisplayName("전원을 끄는 명령이 보내지지 않으면 다음 주기에 다시 하고, 시한이 지나면 닫는다")
    void powerOffNotSent() {
        given(powerService.reset(TARGET, RedfishResetType.FORCE_OFF))
                .willReturn(PowerControlResult.failed(RedfishPowerState.ON, "BMC 가 명령을 거절했습니다."));

        step.execute(at(SOON));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.REQUESTED);

        step.execute(at(EXPIRED));
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.POWER_OFF_FAILED);
        assertThat(collection.getFailureDetail()).isEqualTo("BMC 가 명령을 거절했습니다.");
    }
}
