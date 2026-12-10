package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 수집의 굽기 요청을 굽기 시작 기록이 커밋된 뒤에 보낸다.
 * 보내다 예외가 나면 기록은 작업 경로 없이 굽는 중으로 남고, 실행기가 다시 보내지 않고 굽기 시한까지 기다린다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BiosCollectionFlashSender {

    private final FirmwareImageTokenRegistry tokenRegistry;
    private final BiosCollectionFlashSettlement settlement;
    private final Clock clock;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void send(CollectionFlashStartRecordedEvent recorded) {
        try {
            UUID token = tokenRegistry.issue(recorded.guestServerId(), FirmwareAxis.BIOS, recorded.imagePath());
            recorded.provider().startFlash(recorded.target(), FirmwareAxis.BIOS, tokenRegistry.urlFor(token))
                    .filter(path -> !path.isBlank())
                    .ifPresentOrElse(path -> settlement.accepted(recorded, path),
                            () -> settlement.rejected(recorded, LocalDateTime.now(clock)));
        } catch (RuntimeException e) {
            log.error("[collection] {} — BIOS 굽기 요청의 결과를 적지 못했다", recorded.guestServerId(), e);
        }
    }
}
