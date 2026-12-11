package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionTimeouts;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.step.FlashAxisStep;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 서버가 부팅해 온 뒤 BMC 에서 BIOS 버전을 읽어 구운 버전과 견준다.
 * 읽지 못하거나 다르면 유예 동안 다시 읽는다. 굽기 직후의 BMC 가 옛 버전을 잠깐 답하는지 실기로 확인한 적이 없다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VerifyCollectionStep implements CollectionStep {

    private final CollectionTimeouts timeouts;

    @Override
    public int order() {
        return 6;
    }

    @Override
    public boolean matches(CollectionContext context) {
        return context.collection().getStage() == BiosCollectionStage.AWAITING_RETURN;
    }

    @Override
    public void execute(CollectionContext context) {
        BiosCollection collection = context.collection();
        if (!context.serverReturned()) {
            if (timeouts.isExpired(collection.getWaitSince(), timeouts.returnLimit(), context.now())) {
                collection.fail(BiosCollectionFailure.RETURN_TIMEOUT, null, context.now());
            }
            return;
        }
        Optional<String> read = context.provider().readVersion(context.target(), FirmwareAxis.BIOS);
        if (read.isPresent() && FlashAxisStep.sameVersion(read.get(), collection.getTargetVersion())) {
            collection.markVerified(read.get(), context.now());
            log.info("[collection] {} — 버전 확인 완료 : {}", context.server().getId(), read.get());
            return;
        }
        if (!timeouts.isExpired(settleSince(context), timeouts.verifySettle(), context.now())) {
            return;
        }
        if (read.isEmpty()) {
            collection.fail(BiosCollectionFailure.VERSION_UNREADABLE, null, context.now());
        } else {
            collection.fail(BiosCollectionFailure.VERSION_MISMATCH,
                    "구운 버전 " + collection.getTargetVersion() + ", 읽은 버전 " + read.get() + ".", context.now());
        }
    }

    /** 유예의 기점. 서버가 부팅해 온 때와 이 단계를 다시 연 때 가운데 늦은 쪽이다. */
    private static LocalDateTime settleSince(CollectionContext context) {
        LocalDateTime booted = context.server().getLastBootAt();
        LocalDateTime waited = context.collection().getWaitSince();
        return booted.isAfter(waited) ? booted : waited;
    }
}
