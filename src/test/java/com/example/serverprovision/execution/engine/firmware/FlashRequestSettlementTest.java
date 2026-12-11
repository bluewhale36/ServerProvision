package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.global.redfish.RedfishTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 보낸 굽기 요청의 결과가 그 시작 기록에 어떻게 적히는지 고정한다. 새 트랜잭션으로 적는다는 것은 선언으로 고정한다. */
@ExtendWith(MockitoExtension.class)
class FlashRequestSettlementTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 4, 18, 0);
    private static final String TASK = "/redfish/v1/TaskService/TaskMonitors/14";

    @Mock ProvisioningHistoryRepository historyRepository;
    @Mock ProvisioningProgressRepository progressRepository;
    @Mock FirmwareImageTokenRegistry tokenRegistry;
    @Mock ProvisioningHistoryRecorder recorder;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock FirmwareUpdateProvider provider;

    private FlashRequestSettlement settlement;
    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    private ProvisioningHistory startRow;
    private FlashStartRecordedEvent recorded;

    @BeforeEach
    void setUp() {
        settlement = new FlashRequestSettlement(historyRepository, progressRepository, tokenRegistry,
                new FlashLedger(recorder), eventPublisher);
        startRow = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("MS73-HB1 BIOS", "F46", 3L, null));
        recorded = new FlashStartRecordedEvent(startRow.getId(), server.getId(), FirmwareAxis.BIOS, provider,
                new RedfishTarget("10.10.0.51", "BOARD-SERIAL"), Path.of("/opt/fw/bios/image.RBU"), "MS73-HB1 BIOS (F46)");
    }

    @Test
    @DisplayName("받아들여진 요청: 시작 기록에 작업 경로를 적는다. 기록은 열린 채이고, 요청 뒤에 기록하던 때와 글자까지 같다")
    void accepted_writesTheTaskPathOnTheStartRow() {
        given(historyRepository.findById(startRow.getId())).willReturn(Optional.of(startRow));

        settlement.accepted(recorded, TASK);

        assertThat(startRow.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(startRow.flashTaskPath()).isEqualTo(TASK);
        assertThat(startRow.getStatusMeta())
                .isEqualTo(ProvisioningHistory.flashTargetMeta("MS73-HB1 BIOS", "F46", 3L, TASK));
        verify(tokenRegistry, never()).revoke(any(), any());
        verify(eventPublisher).publishEvent((Object) new GuestServerChangedEvent(server.getId()));
    }

    @Test
    @DisplayName("거절된 요청: 토큰을 거두고 시작 기록을 실패로 닫는다. 프로비저닝도 실패가 되고, 무엇을 구우려 했는지는 남는다")
    void rejected_closesTheStartRowAsFailed() {
        ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(T).build();
        progress.start(T);
        given(historyRepository.findById(startRow.getId())).willReturn(Optional.of(startRow));
        given(progressRepository.findByGuestServer_Id(server.getId())).willReturn(Optional.of(progress));

        settlement.rejected(recorded, T.plusSeconds(3));

        verify(tokenRegistry).revoke(server.getId(), FirmwareAxis.BIOS);
        assertThat(startRow.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(startRow.flashFailureReason()).isEqualTo(FlashLedger.FLASH_EXCEPTION);
        assertThat(startRow.flashDetail()).isEqualTo("굽기 요청이 받아들여지지 않았습니다.");
        assertThat(startRow.flashResourceName()).isEqualTo("MS73-HB1 BIOS");
        assertThat(startRow.flashTargetVersion()).isEqualTo("F46");
        assertThat(progress.isFailed()).isTrue();
        // 실패 기록을 따로 한 줄 더 남기지 않는다.
        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
        verify(eventPublisher).publishEvent((Object) new GuestServerChangedEvent(server.getId()));
    }

    @Test
    @DisplayName("받아들여진 요청: 이미 닫힌 기록에는 작업 경로를 적지 못한다. 조용히 지나가지 않고 예외로 끝난다")
    void accepted_failsWhenTheStartRowIsNoLongerOpen() {
        startRow.closeFlash(ProvisioningStatus.FAILED, FlashLedger.FLASH_UNSETTLED, "굽기 요청이 BMC 에 전달됐는지 확인하지 못했습니다.", T);
        given(historyRepository.findById(startRow.getId())).willReturn(Optional.of(startRow));

        assertThatThrownBy(() -> settlement.accepted(recorded, TASK)).isInstanceOf(IllegalStateException.class);

        assertThat(startRow.flashTaskPath()).isEmpty();
        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("시작 기록을 찾지 못하면 예외로 끝난다. 결과를 적었다고 넘어가지 않는다")
    void missingStartRowFails() {
        given(historyRepository.findById(startRow.getId())).willReturn(Optional.empty());

        assertThatThrownBy(() -> settlement.accepted(recorded, TASK)).isInstanceOf(NoSuchElementException.class);

        verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("배선 선언: 결과는 새 트랜잭션으로 적는다. 커밋 뒤의 자리에서는 새로 열지 않으면 쓴 것이 커밋되지 않는다")
    void wiringDeclared() throws NoSuchMethodException {
        Transactional accepted = FlashRequestSettlement.class
                .getMethod("accepted", FlashStartRecordedEvent.class, String.class).getAnnotation(Transactional.class);
        Transactional rejected = FlashRequestSettlement.class
                .getMethod("rejected", FlashStartRecordedEvent.class, LocalDateTime.class).getAnnotation(Transactional.class);

        assertThat(accepted.propagation()).isEqualTo(Propagation.REQUIRES_NEW);
        assertThat(rejected.propagation()).isEqualTo(Propagation.REQUIRES_NEW);
    }
}
