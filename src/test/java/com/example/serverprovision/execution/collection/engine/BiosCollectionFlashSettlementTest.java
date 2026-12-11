package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.global.redfish.RedfishTarget;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Optional;

import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashing;
import static com.example.serverprovision.support.BiosCollectionFixtures.requested;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 수집의 굽기 요청이 받은 결과를 적는다. 받아들여지면 작업 경로를, 거절되면 전원을 되돌리는 단계를 남긴다. */
class BiosCollectionFlashSettlementTest {

    private static final String TASK = "/redfish/v1/TaskService/TaskMonitors/14";
    private static final LocalDateTime NOW = T0.plusSeconds(25);

    private final BiosCollectionRepository repository = mock(BiosCollectionRepository.class);
    private final FirmwareImageTokenRegistry tokenRegistry = mock(FirmwareImageTokenRegistry.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final BiosCollectionFlashSettlement settlement =
            new BiosCollectionFlashSettlement(repository, tokenRegistry, events);

    private final GuestServer server = server();
    private final CollectionFlashStartRecordedEvent recorded = new CollectionFlashStartRecordedEvent(3L,
            server.getId(), mock(FirmwareUpdateProvider.class), new RedfishTarget("10.10.0.51", "BOARD-SERIAL"),
            Path.of("/opt/fw/bios/image.RBU"), "F47");

    private BiosCollection stored(BiosCollection collection) {
        given(repository.findById(3L)).willReturn(Optional.of(collection));
        return collection;
    }

    @Test
    @DisplayName("받아들여지면 작업 경로를 적고 서버 변경을 알린다")
    void accepted() {
        BiosCollection collection = stored(flashing(server, firmware(board())));

        settlement.accepted(recorded, TASK);

        assertThat(collection.getFlashTaskPath()).isEqualTo(TASK);
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.FLASHING);
        verify(events).publishEvent(new GuestServerChangedEvent(server.getId()));
    }

    @Test
    @DisplayName("굽는 중이 아닌 기록에는 작업 경로를 적지 않고 예외를 낸다")
    void acceptedOnAWrongStage() {
        stored(requested(server, firmware(board())));

        assertThatThrownBy(() -> settlement.accepted(recorded, TASK)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("거절되면 이미지 토큰을 거두고 전원을 되돌리는 단계로 넘긴다. 닫는 것은 전원을 되돌린 뒤다")
    void rejected() {
        BiosCollection collection = stored(flashing(server, firmware(board())));

        settlement.rejected(recorded, NOW);

        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.ABORTING);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_REJECTED);
        assertThat(collection.isRunning()).isTrue();
        verify(tokenRegistry).revoke(server.getId(), FirmwareAxis.BIOS);
        verify(events).publishEvent(new GuestServerChangedEvent(server.getId()));
    }

    @Test
    @DisplayName("배선 선언: 두 결과 모두 새 트랜잭션으로 적는다. 요청은 굽기 시작을 적은 주기가 커밋된 뒤에 나가기 때문이다")
    void wiringDeclared() throws NoSuchMethodException {
        assertThat(BiosCollectionFlashSettlement.class
                .getMethod("accepted", CollectionFlashStartRecordedEvent.class, String.class)
                .getAnnotation(Transactional.class).propagation()).isEqualTo(Propagation.REQUIRES_NEW);
        assertThat(BiosCollectionFlashSettlement.class
                .getMethod("rejected", CollectionFlashStartRecordedEvent.class, LocalDateTime.class)
                .getAnnotation(Transactional.class).propagation()).isEqualTo(Propagation.REQUIRES_NEW);
    }
}
