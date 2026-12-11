package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 보낸 굽기 요청의 결과를 그 시작 기록에 적는다. 시작 기록을 남긴 주기의 트랜잭션은 이미 끝났으므로 새 트랜잭션으로 적는다.
 * 커밋 뒤의 수신 자리에서는 앞 트랜잭션의 자원이 아직 묶여 있어, 새 트랜잭션을 열지 않으면 쓴 것이 커밋되지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlashRequestSettlement implements FlashRequestSettler<FlashStartRecordedEvent> {

    private final ProvisioningHistoryRepository historyRepository;
    private final ProvisioningProgressRepository progressRepository;
    private final FirmwareImageTokenRegistry tokenRegistry;
    private final FlashLedger ledger;
    private final ApplicationEventPublisher eventPublisher;

    /** 요청이 받아들여졌다. 받은 작업 경로를 적는다. 다음 주기가 그 경로로 진행을 읽는다. */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void accepted(FlashStartRecordedEvent recorded, String taskPath) {
        if (!startRowOf(recorded).assignFlashTask(taskPath)) {
            // 적지 못하고 지나가면 받아들여진 요청이 기록에 남지 않는다. 보낸 쪽이 로그로 남기게 예외로 드러낸다.
            throw new IllegalStateException("열린 굽기 시작 기록이 아니라 작업 경로를 적지 못했다: " + recorded);
        }
        log.info("[flash] {} — {} 굽기 요청 접수 : {}", recorded.guestServerId(), recorded.axis().label(),
                recorded.display());
        eventPublisher.publishEvent(new GuestServerChangedEvent(recorded.guestServerId()));
    }

    /** 요청이 받아들여지지 않았다. 내준 토큰을 거두고 시작 기록을 실패로 닫는다. 무엇을 구우려 했는지는 기록에 남는다. */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void rejected(FlashStartRecordedEvent recorded, LocalDateTime now) {
        tokenRegistry.revoke(recorded.guestServerId(), recorded.axis());
        ProvisioningProgress progress = progressRepository.findByGuestServer_Id(recorded.guestServerId()).orElseThrow();
        ledger.failFlash(startRowOf(recorded), progress, FlashLedger.FLASH_EXCEPTION,
                "굽기 요청이 받아들여지지 않았습니다.", now);
        eventPublisher.publishEvent(new GuestServerChangedEvent(recorded.guestServerId()));
    }

    private ProvisioningHistory startRowOf(FlashStartRecordedEvent recorded) {
        return historyRepository.findById(recorded.historyId()).orElseThrow();
    }
}
