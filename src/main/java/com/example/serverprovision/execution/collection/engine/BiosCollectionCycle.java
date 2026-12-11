package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.collection.engine.step.CollectionStepRegistry;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** 수집 한 건을 한 걸음 진행한다. 지금 단계에 맞는 행 하나를 실행하고 커밋한다. */
@Component
@RequiredArgsConstructor
public class BiosCollectionCycle {

    private final BiosCollectionRepository collectionRepository;
    private final GuestServerDetailRepository detailRepository;
    private final List<FirmwareUpdateProvider> providers;
    private final CollectionStepRegistry stepRegistry;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public void advance(Long collectionId, LocalDateTime now) {
        BiosCollection collection = collectionRepository.findById(collectionId).orElse(null);
        if (collection == null || !collection.isRunning()) {
            return;
        }
        CollectionContext context = contextOf(collection, now);
        stepRegistry.firstMatching(context).ifPresent(step -> {
            step.execute(context);
            eventPublisher.publishEvent(new GuestServerChangedEvent(context.server().getId()));
        });
    }

    private CollectionContext contextOf(BiosCollection collection, LocalDateTime now) {
        GuestServer server = collection.getGuestServer();
        GuestServerDetail detail = detailRepository.findByServerIdWithBoardModel(server.getId()).orElseThrow();
        FirmwareUpdateProvider provider = providers.stream()
                .filter(candidate -> candidate.supports(server, detail))
                .findFirst().orElseThrow();
        return new CollectionContext(collection, server, detail, provider, now);
    }
}
