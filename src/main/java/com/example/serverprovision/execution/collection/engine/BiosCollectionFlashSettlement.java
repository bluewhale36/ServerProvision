package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashRequestSettler;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 수집의 굽기 요청이 받은 결과를 새 트랜잭션으로 적는다. 요청은 굽기 시작을 적은 주기가 커밋된 뒤에 나간다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class BiosCollectionFlashSettlement implements FlashRequestSettler<CollectionFlashStartRecordedEvent> {

    private final BiosCollectionRepository collectionRepository;
    private final FirmwareImageTokenRegistry tokenRegistry;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void accepted(CollectionFlashStartRecordedEvent recorded, String taskPath) {
        if (!collectionOf(recorded).assignFlashTask(taskPath)) {
            throw new IllegalStateException("굽는 중인 수집이 아니라 작업 경로를 적지 못했다: " + recorded);
        }
        log.info("[collection] {} — BIOS 굽기 요청 접수 : {}", recorded.guestServerId(), recorded.display());
        eventPublisher.publishEvent(new GuestServerChangedEvent(recorded.guestServerId()));
    }

    /** BMC 가 요청을 받아들이지 않았다. BIOS 는 그대로이므로 전원을 되돌린 뒤 닫게 한다. */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void rejected(CollectionFlashStartRecordedEvent recorded, LocalDateTime now) {
        tokenRegistry.revoke(recorded.guestServerId(), FirmwareAxis.BIOS);
        collectionOf(recorded).abort(BiosCollectionFailure.FLASH_REJECTED, null, now);
        log.warn("[collection] {} — BIOS 굽기 요청 거절", recorded.guestServerId());
        eventPublisher.publishEvent(new GuestServerChangedEvent(recorded.guestServerId()));
    }

    private BiosCollection collectionOf(CollectionFlashStartRecordedEvent recorded) {
        return collectionRepository.findById(recorded.collectionId()).orElseThrow();
    }
}
