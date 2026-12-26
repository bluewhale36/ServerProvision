package com.example.serverprovision.execution.collection.service;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionEntry;
import com.example.serverprovision.execution.collection.exception.BiosCollectionForbiddenException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotFoundException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotRetryableException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotStartableException;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.global.exception.UniqueViolations;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.UUID;

/** BIOS 자료 수집을 시작하고 재시도한다. 굽기는 실행기가 수집 기록을 읽어 진행한다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BiosCollectionCommandService {

    static final String SUPERSEDED = "이 서버에 더 최근의 BIOS 자료 수집이 있어 재시도할 수 없습니다.";
    static final String NOT_RETRYABLE = "재시도할 수 없는 BIOS 자료 수집입니다.";

    private final BiosCollectionRepository collectionRepository;
    private final GuestServerRepository guestServerRepository;
    private final BiosRepository biosRepository;
    private final BiosCollectionEligibility eligibility;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /** 서버 개요에서 시작한다. 승인된 펌웨어는 받지 않는다. */
    @Transactional
    public Long start(UUID guestServerId, Long biosId, Collection<Role> roles, String requestedBy) {
        requireCollector(roles);
        GuestServer server = serverOf(guestServerId);
        BoardBIOS bios = biosRepository.findById(biosId).orElseThrow(() -> new BiosNotFoundException(null, biosId));
        return open(server, bios, BiosCollectionEntry.SERVER_OVERVIEW, requestedBy);
    }

    /** BIOS 파일 관리의 펌웨어 칸에서 시작한다. 주소의 메인보드와 펌웨어가 짝이 아니면 404 다. */
    @Transactional
    public Long startFromFirmware(Long boardId, Long biosId, UUID guestServerId, Collection<Role> roles,
                                  String requestedBy) {
        requireCollector(roles);
        GuestServer server = serverOf(guestServerId);
        BoardBIOS bios = biosRepository.findByIdAndBoardModel_Id(biosId, boardId)
                .orElseThrow(() -> new BiosNotFoundException(boardId, biosId));
        return open(server, bios, BiosCollectionEntry.FIRMWARE_PANEL, requestedBy);
    }

    private Long open(GuestServer server, BoardBIOS bios, BiosCollectionEntry entry, String requestedBy) {
        UUID guestServerId = server.getId();
        eligibility.firstServerBlock(server).ifPresent(BiosCollectionCommandService::rejectStart);
        eligibility.firmwareBlock(server, bios, entry).ifPresent(BiosCollectionCommandService::rejectStart);
        BiosCollection opened = saveOrReject(BiosCollection.request(server, bios, requestedBy, LocalDateTime.now(clock)),
                "BIOS 자료 수집을 시작하지 못했습니다.");
        log.info("[collection] {} 수집 시작 : {} {} by {}", guestServerId, bios.getName(), bios.getVersion(), requestedBy);
        eventPublisher.publishEvent(new GuestServerChangedEvent(guestServerId));
        return opened.getId();
    }

    @Transactional
    public void retry(UUID guestServerId, Long collectionId, Collection<Role> roles) {
        requireCollector(roles);
        GuestServer server = serverOf(guestServerId);
        BiosCollection collection = collectionRepository.findByIdAndGuestServer_Id(collectionId, guestServerId)
                .orElseThrow(() -> new BiosCollectionNotFoundException(guestServerId, collectionId));
        if (!collection.isRetryable()) {
            throw new BiosCollectionNotRetryableException(NOT_RETRYABLE);
        }
        if (!eligibility.offeredOn(server)) {
            throw new BiosCollectionNotRetryableException(eligibility.serverBlocks(server).getFirst());
        }
        boolean latest = collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(guestServerId)
                .map(found -> found.getId().equals(collectionId)).orElse(false);
        if (!latest) {
            throw new BiosCollectionNotRetryableException(SUPERSEDED);
        }
        collection.reopenForRetry(LocalDateTime.now(clock));
        saveOrReject(collection, "BIOS 자료 수집을 재시도하지 못했습니다.");
        log.info("[collection] {} 수집 재시도 : {}", guestServerId, collectionId);
        eventPublisher.publishEvent(new GuestServerChangedEvent(guestServerId));
    }

    /**
     * 같은 서버나 같은 펌웨어에 진행 중인 수집이 이미 있으면 유일 색인이 저장을 거절한다.
     *
     * @param failed 그 밖의 까닭으로 저장하지 못했을 때의 문장
     */
    private BiosCollection saveOrReject(BiosCollection collection, String failed) {
        try {
            return collectionRepository.saveAndFlush(collection);
        } catch (DataIntegrityViolationException e) {
            UniqueViolations.rethrowUnlessDuplicate(e, failed);
            throw new BiosCollectionNotStartableException(ServerCollectionBlock.IN_PROGRESS.getMessage());
        }
    }

    private GuestServer serverOf(UUID guestServerId) {
        return guestServerRepository.findById(guestServerId)
                .orElseThrow(() -> new GuestServerNotFoundException(guestServerId));
    }

    private static void requireCollector(Collection<Role> roles) {
        if (!BiosAction.COLLECT.allows(roles)) {
            throw new BiosCollectionForbiddenException();
        }
    }

    private static void rejectStart(String reason) {
        throw new BiosCollectionNotStartableException(reason);
    }
}
