package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionFlashStartRecordedEvent;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.collection.spi.BiosCollectionImagePort;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;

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

/**
 * 3 행. BMC 신원이 맞고 전원이 꺼진 것을 읽은 뒤에만 굽기 시작을 적는다.
 * 굽기 요청은 이 주기에서 보내지 않고 사건으로 넘긴다.
 */
class StartCollectionFlashStepTest {

    /** 전원 차단은 T0 + 10 초다. 꺼짐 확인의 시한 3 분의 앞과 뒤. */
    private static final LocalDateTime SOON = T0.plusSeconds(20);
    private static final LocalDateTime EXPIRED = T0.plusMinutes(4);

    private final BmcIdentityProbe identityProbe = mock(BmcIdentityProbe.class);
    private final RedfishPowerService powerService = mock(RedfishPowerService.class);
    private final BiosCollectionImagePort imagePort = mock(BiosCollectionImagePort.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final StartCollectionFlashStep step = new StartCollectionFlashStep(
            new com.example.serverprovision.execution.collection.engine.CollectionIdentity(identityProbe), powerService, imagePort,
            CollectionStepFixtures.timeouts(), events);

    private final GuestServer server = server();
    private final BoardModel board = board();
    private final BoardBIOS bios = firmware(board);
    private final GuestServerDetail detail = CollectionStepFixtures.detail(server, board);
    private final BiosCollection collection = poweredOff();

    private BiosCollection poweredOff() {
        BiosCollection opened = requested(server, bios);
        ReflectionTestUtils.setField(opened, "id", 3L);
        opened.markPoweredOff(T0.plusSeconds(10));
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
    @DisplayName("전원이 꺼졌으면 굽기 시작을 적고 사건을 낸다. 이 주기에서는 BMC 에 굽기를 요청하지 않는다")
    void recordsTheStartAndPublishes() {
        powerIs(RedfishPowerState.OFF);
        given(imagePort.resolve(47L, board.getId()))
                .willReturn(AxisResolution.selected(47L, "MS73-HB1 BIOS", "F47", "/opt/fw/bios/image.RBU"));

        step.execute(at(SOON));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.FLASHING);
        assertThat(collection.getFlashStartedAt()).isEqualTo(SOON);
        assertThat(collection.getFlashTaskPath()).isNull();
        ArgumentCaptor<CollectionFlashStartRecordedEvent> published =
                ArgumentCaptor.forClass(CollectionFlashStartRecordedEvent.class);
        verify(events).publishEvent(published.capture());
        assertThat(published.getValue().collectionId()).isEqualTo(3L);
        assertThat(published.getValue().guestServerId()).isEqualTo(server.getId());
        assertThat(published.getValue().target()).isEqualTo(TARGET);
        assertThat(published.getValue().imagePath()).isEqualTo(Path.of("/opt/fw/bios/image.RBU"));
        verify(provider, never()).startFlash(any(), any(), any());
    }

    @Test
    @DisplayName("전원이 아직 꺼지지 않았으면 기다린다. 굽기 시작을 적지 않는다")
    void waitsUntilPowerIsOff() {
        powerIs(RedfishPowerState.POWERING_OFF);

        step.execute(at(SOON));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.POWERED_OFF);
        verify(events, never()).publishEvent(any());
        verify(imagePort, never()).resolve(any(), any());
    }

    @Test
    @DisplayName("시한까지 꺼지지 않으면 그만둔다. 전원을 되돌린 뒤 닫게 한다")
    void abortsWhenPowerNeverGoesOff() {
        powerIs(RedfishPowerState.ON);

        step.execute(at(EXPIRED));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.ABORTING);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.POWER_OFF_FAILED);
        assertThat(collection.isRunning()).isTrue();
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("그 사이 펌웨어 파일을 쓸 수 없게 됐으면 굽지 않고 그만둔다")
    void abortsWhenTheImageIsGone() {
        powerIs(RedfishPowerState.OFF);
        given(imagePort.resolve(47L, board.getId())).willReturn(AxisResolution.of(FirmwareAxisReason.FILE_MISSING));

        step.execute(at(SOON));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.ABORTING);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FIRMWARE_UNUSABLE);
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("다른 장비가 답하면 굽기 시작을 적지 않고 그만둔다. 전원 상태도 읽지 않는다")
    void abortsWhenAnotherDeviceAnswers() {
        identityIs(BmcIdentity.MISMATCHED);

        step.execute(at(SOON));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.ABORTING);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.BMC_IDENTITY_MISMATCH);
        verify(events, never()).publishEvent(any());
        verify(powerService, never()).powerState(any());
        verify(imagePort, never()).resolve(any(), any());
    }

    @Test
    @DisplayName("BMC 에 닿지 못하면 시한 안에서는 기다리고, 시한이 지나면 그만둔다. 어느 쪽도 굽기 시작을 적지 않는다")
    void waitsThenAbortsWhenTheBmcIsUnreachable() {
        identityIs(BmcIdentity.UNREACHABLE);

        step.execute(at(SOON));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.POWERED_OFF);

        step.execute(at(EXPIRED));
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.ABORTING);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.BMC_UNREACHABLE);
        verify(events, never()).publishEvent(any());
        verify(powerService, never()).powerState(any());
    }

    @Test
    @DisplayName("닿지 못하다가 다음 주기에 신원이 맞고 전원이 꺼져 있으면 그때 굽기 시작을 적는다")
    void startsOnceTheBmcAnswersAgain() {
        identityIs(BmcIdentity.UNREACHABLE);
        step.execute(at(SOON));
        verify(events, never()).publishEvent(any());

        identityIs(BmcIdentity.MATCHED);
        powerIs(RedfishPowerState.OFF);
        given(imagePort.resolve(47L, board.getId()))
                .willReturn(AxisResolution.selected(47L, "MS73-HB1 BIOS", "F47", "/opt/fw/bios/image.RBU"));
        step.execute(at(SOON.plusSeconds(10)));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.FLASHING);
        verify(events).publishEvent(any(CollectionFlashStartRecordedEvent.class));
    }

    @Test
    @DisplayName("신원 판정을 받지 못하면(일치가 아니면) 전원이 꺼져 있어도 굽기 시작을 적지 않는다")
    void doesNotStartWithoutAMatch() {
        given(identityProbe.probe(eq(provider), eq(TARGET), eq("BOARD-SERIAL"), eq(detail), any())).willReturn(null);
        powerIs(RedfishPowerState.OFF);

        step.execute(at(SOON));

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.POWERED_OFF);
        verify(events, never()).publishEvent(any());
    }
}
