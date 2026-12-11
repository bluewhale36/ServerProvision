package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.global.redfish.RedfishTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 굽기 요청은 시작 기록이 커밋된 뒤에만 나간다. 되돌릴 수 없는 요청이라, 보냈다는 기록이 먼저 확정돼야 한다.
 * 여기서는 보내는 순서와 결과를 넘기는 자리를 고정한다. 커밋 뒤에만 불린다는 것은 선언과 실제 트랜잭션 테스트가 고정한다.
 */
@ExtendWith(MockitoExtension.class)
class FlashRequestSenderTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 4, 18, 0);
    private static final String URL = "http://server/api/pxe/v1/firmware/tok";
    private static final RedfishTarget TARGET = new RedfishTarget("10.10.0.51", "BOARD-SERIAL");

    @Mock FirmwareImageTokenRegistry tokenRegistry;
    @Mock FlashRequestSettlement settlement;
    @Mock FirmwareUpdateProvider provider;

    private FlashRequestSender sender;
    private FlashStartRecordedEvent recorded;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        sender = new FlashRequestSender(tokenRegistry, settlement, clock);
        recorded = new FlashStartRecordedEvent(UUID.randomUUID(), UUID.randomUUID(), FirmwareAxis.BIOS, provider,
                TARGET, Path.of("/opt/fw/bios/image.RBU"), "MS73-HB1 BIOS (F46)");
        UUID token = UUID.randomUUID();
        // 선언만 보는 테스트는 토큰을 쓰지 않는다.
        lenient().when(tokenRegistry.issue(recorded.guestServerId(), FirmwareAxis.BIOS, recorded.imagePath())).thenReturn(token);
        lenient().when(tokenRegistry.urlFor(token)).thenReturn(URL);
    }

    @Test
    @DisplayName("토큰을 내고 요청을 보낸 뒤, 받아들여지면 받은 작업 경로를 결과로 넘긴다")
    void acceptedRequestSettlesWithTheTaskPath() {
        given(provider.startFlash(TARGET, FirmwareAxis.BIOS, URL))
                .willReturn(new FlashRequestOutcome.Accepted("/redfish/v1/TaskService/TaskMonitors/14"));

        sender.send(recorded);

        InOrder order = inOrder(tokenRegistry, provider, settlement);
        order.verify(tokenRegistry).issue(recorded.guestServerId(), FirmwareAxis.BIOS, recorded.imagePath());
        order.verify(provider).startFlash(TARGET, FirmwareAxis.BIOS, URL);
        order.verify(settlement).accepted(recorded, "/redfish/v1/TaskService/TaskMonitors/14");
        verify(settlement, never()).rejected(any(), any());
    }

    @Test
    @DisplayName("BMC 가 요청을 거절하면 거절로 넘긴다")
    void rejectedRequestSettlesAsRejected() {
        given(provider.startFlash(TARGET, FirmwareAxis.BIOS, URL)).willReturn(new FlashRequestOutcome.Refused());

        sender.send(recorded);

        verify(settlement).rejected(recorded, NOW);
        verify(settlement, never()).accepted(any(), any());
    }

    @Test
    @DisplayName("응답을 받지 못한 요청은 결과를 적지 않는다. BMC 가 굽는 중일 수 있어 거절로 닫지 않고 토큰도 거두지 않는다")
    void unansweredRequestIsNotSettled() {
        given(provider.startFlash(TARGET, FirmwareAxis.BIOS, URL)).willReturn(new FlashRequestOutcome.Unanswered());

        sender.send(recorded);

        verify(settlement, never()).rejected(any(), any());
        verify(settlement, never()).accepted(any(), any());
        verify(tokenRegistry, never()).revoke(any(), any());
    }

    @Test
    @DisplayName("요청이 예상하지 못한 예외로 끝나면 결과를 적지 않고 예외도 올리지 않는다. 기록은 작업 경로 없이 남는다")
    void unexpectedFailureLeavesTheStartRowUnsettled() {
        given(provider.startFlash(any(), any(), any())).willThrow(new IllegalStateException("예상하지 못한 오류"));

        assertThatCode(() -> sender.send(recorded)).doesNotThrowAnyException();

        verify(settlement, never()).accepted(any(), any());
        verify(settlement, never()).rejected(any(), any());
    }

    @Test
    @DisplayName("결과를 적는 저장이 실패해도 예외를 올리지 않는다. 커밋이 끝난 뒤라 주기를 되돌릴 수 없다")
    void failureToSettleIsNotRethrown() {
        given(provider.startFlash(TARGET, FirmwareAxis.BIOS, URL))
                .willReturn(new FlashRequestOutcome.Accepted("/redfish/v1/TaskService/TaskMonitors/14"));
        willThrow(new org.springframework.dao.DataIntegrityViolationException("CONSTRAINT failed"))
                .given(settlement).accepted(any(), any());

        assertThatCode(() -> sender.send(recorded)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("배선 선언: 커밋 뒤에만 받는다. 트랜잭션 밖에서 낸 것은 받지 않는다")
    void wiringDeclared() throws NoSuchMethodException {
        TransactionalEventListener annotation = FlashRequestSender.class
                .getMethod("send", FlashStartRecordedEvent.class).getAnnotation(TransactionalEventListener.class);

        assertThat(annotation).isNotNull();
        assertThat(annotation.phase()).isEqualTo(TransactionPhase.AFTER_COMMIT);
        // 시작 기록의 커밋 없이 요청이 나가는 길을 두지 않는다.
        assertThat(annotation.fallbackExecution()).isFalse();
    }

    @Test
    @DisplayName("시작 기록의 사건을 글자로 찍어도 대상의 보드 시리얼이 나가지 않는다")
    void recordedStartDoesNotPrintTheBoardSerial() {
        assertThat(recorded.toString())
                .contains(recorded.guestServerId().toString())
                .doesNotContain("BOARD-SERIAL");
    }
}
