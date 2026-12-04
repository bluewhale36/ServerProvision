package com.example.serverprovision.execution.engine.firmware;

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
 * 굽기 시작 기록이 커밋된 뒤에 굽기 요청을 보내고 그 결과를 적는다. 기록이 커밋되지 않으면 불리지 않아 요청도 나가지 않는다.
 *
 * <p>굽기 요청은 되돌릴 수 없고, 굽는 중일지 모르는 BMC 에 같은 요청을 다시 보내면 안 된다. 그래서 요청을 보냈다는 흔적인
 * 시작 기록이 먼저 확정돼야 한다. 결과를 적지 못하면 그 기록이 작업 경로 없이 열린 채 남는다. 다음 주기는 그런 기록을
 * 다시 보내지 않고 실패로 닫는다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlashRequestSender {

    private final FirmwareImageTokenRegistry tokenRegistry;
    private final FlashRequestSettlement settlement;
    private final Clock clock;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void send(FlashStartRecordedEvent recorded) {
        try {
            UUID token = tokenRegistry.issue(recorded.guestServerId(), recorded.axis(), recorded.imagePath());
            // 빈 작업 경로는 거절로 본다. 진행을 읽을 길이 없다.
            recorded.provider().startFlash(recorded.target(), recorded.axis(), tokenRegistry.urlFor(token))
                    .filter(path -> !path.isBlank())
                    .ifPresentOrElse(path -> settlement.accepted(recorded, path),
                            () -> settlement.rejected(recorded, LocalDateTime.now(clock)));
        } catch (RuntimeException e) {
            // 커밋이 끝난 뒤라 이 예외는 주기를 되돌리지 못한다. 기록은 작업 경로 없이 남고 다음 주기가 실패로 닫는다.
            log.error("[flash] {} — {} 굽기 요청의 결과를 적지 못했다", recorded.guestServerId(),
                    recorded.axis().label(), e);
        }
    }
}
