package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.FlashRequestOutcome;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.global.redfish.RedfishTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 수집의 굽기 요청은 굽기 시작 기록이 커밋된 뒤에만 나간다. 여기서는 보내는 순서와 결과를 넘기는 자리를 고정한다. */
class BiosCollectionFlashSenderTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 10, 0);
    private static final String URL = "http://server/api/pxe/v1/firmware/tok";
    private static final String TASK = "/redfish/v1/TaskService/TaskMonitors/14";
    private static final RedfishTarget TARGET = new RedfishTarget("10.10.0.51", "BOARD-SERIAL");

    private final FirmwareImageTokenRegistry tokenRegistry = mock(FirmwareImageTokenRegistry.class);
    private final BiosCollectionFlashSettlement settlement = mock(BiosCollectionFlashSettlement.class);
    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final BiosCollectionFlashSender sender = new BiosCollectionFlashSender(tokenRegistry, settlement,
            Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault()));
    private final CollectionFlashStartRecordedEvent recorded = new CollectionFlashStartRecordedEvent(3L,
            UUID.randomUUID(), provider, TARGET, Path.of("/opt/fw/bios/image.RBU"), "F47");

    @BeforeEach
    void token() {
        UUID token = UUID.randomUUID();
        given(tokenRegistry.issue(recorded.guestServerId(), FirmwareAxis.BIOS, recorded.imagePath())).willReturn(token);
        given(tokenRegistry.urlFor(token)).willReturn(URL);
    }

    @Test
    @DisplayName("토큰을 내고 요청을 보낸 뒤, 받아들여지면 받은 작업 경로를 결과로 넘긴다")
    void accepted() {
        given(provider.startFlash(TARGET, FirmwareAxis.BIOS, URL)).willReturn(new FlashRequestOutcome.Accepted(TASK));

        sender.send(recorded);

        InOrder order = inOrder(tokenRegistry, provider, settlement);
        order.verify(tokenRegistry).issue(recorded.guestServerId(), FirmwareAxis.BIOS, recorded.imagePath());
        order.verify(provider).startFlash(TARGET, FirmwareAxis.BIOS, URL);
        order.verify(settlement).accepted(recorded, TASK);
        verify(settlement, never()).rejected(any(), any());
    }

    @Test
    @DisplayName("BMC 가 요청을 거절하면 거절로 넘긴다")
    void rejected() {
        given(provider.startFlash(TARGET, FirmwareAxis.BIOS, URL)).willReturn(new FlashRequestOutcome.Refused());

        sender.send(recorded);

        verify(settlement).rejected(recorded, NOW);
        verify(settlement, never()).accepted(any(), any());
    }

    @Test
    @DisplayName("응답을 받지 못한 요청은 결과를 적지 않는다. 거절로 닫으면 굽는 중일 수 있는 서버의 전원이 되돌려진다")
    void unansweredIsNotSettled() {
        given(provider.startFlash(TARGET, FirmwareAxis.BIOS, URL)).willReturn(new FlashRequestOutcome.Unanswered());

        sender.send(recorded);

        verify(settlement, never()).rejected(any(), any());
        verify(settlement, never()).accepted(any(), any());
        verify(tokenRegistry, never()).revoke(any(), any());
    }

    @Test
    @DisplayName("요청이 예외로 끝나면 결과를 적지 않고 예외도 올리지 않는다. 기록은 작업 경로 없이 굽는 중으로 남는다")
    void unexpectedFailureLeavesTheRecordUnsettled() {
        given(provider.startFlash(any(), any(), any())).willThrow(new IllegalStateException("요청을 보내다 끊겼다"));

        assertThatCode(() -> sender.send(recorded)).doesNotThrowAnyException();

        verify(settlement, never()).accepted(any(), any());
        verify(settlement, never()).rejected(any(), any());
    }

    @Test
    @DisplayName("결과를 적는 저장이 실패해도 예외를 올리지 않는다. 커밋이 끝난 뒤라 주기를 되돌릴 수 없다")
    void failureToSettleIsNotRethrown() {
        given(provider.startFlash(TARGET, FirmwareAxis.BIOS, URL)).willReturn(new FlashRequestOutcome.Accepted(TASK));
        willThrow(new org.springframework.dao.DataIntegrityViolationException("저장 실패"))
                .given(settlement).accepted(any(), any());

        assertThatCode(() -> sender.send(recorded)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("배선 선언: 커밋 뒤에만 받는다. 트랜잭션 밖에서 낸 것은 받지 않는다")
    void wiringDeclared() throws NoSuchMethodException {
        TransactionalEventListener annotation = BiosCollectionFlashSender.class
                .getMethod("send", CollectionFlashStartRecordedEvent.class)
                .getAnnotation(TransactionalEventListener.class);

        assertThat(annotation).isNotNull();
        assertThat(annotation.phase()).isEqualTo(TransactionPhase.AFTER_COMMIT);
        assertThat(annotation.fallbackExecution()).isFalse();
    }
}
