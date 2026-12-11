package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/** 진행 중인 BIOS 자료 수집을 주기마다 한 걸음씩 진행한다. 수집마다 트랜잭션이 따로라 한 건의 실패가 다른 건을 막지 않는다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class BiosCollectionWorker {

    private final BiosCollectionRepository collectionRepository;
    private final BiosCollectionCycle cycle;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${provision.execution.collection-worker.interval:10s}")
    public void sweep() {
        for (Long collectionId : collectionRepository.findIdsByOutcome(BiosCollectionOutcome.RUNNING)) {
            try {
                cycle.advance(collectionId, LocalDateTime.now(clock));
            } catch (RuntimeException e) {
                log.error("[collection] {} — 수집 주기 실패", collectionId, e);
            }
        }
    }
}
