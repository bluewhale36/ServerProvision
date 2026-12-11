package com.example.serverprovision.execution.collection.service;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse;
import com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse.Shown;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosFirmwareCollectionStatusProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 펌웨어 칸이 보일 BIOS 자료 수집의 상태를 만든다. 버튼을 막는 사유는 시작 가드, 휴지통 이동의 가드와 같은 판정에서 온다.
 * 보일 수집은 진행 중인 것이 먼저고, 없으면 가장 최근에 닫힌 것이다. 재시도가 예전 수집을 다시 열 수 있어 연 순서로 고르지 않는다.
 */
@Service
@RequiredArgsConstructor
public class BiosFirmwareCollectionStatusService implements BiosFirmwareCollectionStatusProvider {

    private final BiosRepository biosRepository;
    private final BiosCollectionRepository collectionRepository;
    private final BiosCollectionEligibility eligibility;
    private final BiosCollectionGuard guard;

    @Override
    @Transactional(readOnly = true)
    public Map<Long, BiosFirmwareCollectionStatusResponse> statusOf(Collection<Long> biosIds) {
        Map<Long, BiosCollection> active = collectionRepository.findActiveByBiosIdIn(biosIds).stream()
                .collect(Collectors.toMap(BiosCollection::getActiveBiosId, Function.identity()));
        Map<Long, BiosCollection> lastClosed = collectionRepository.findLastClosedByBiosIdIn(biosIds).stream()
                .collect(Collectors.toMap(collection -> collection.getBios().getId(), Function.identity(),
                        (one, other) -> one.getId() > other.getId() ? one : other));
        return biosRepository.findAllById(biosIds).stream().collect(Collectors.toMap(BoardBIOS::getId,
                bios -> statusOf(bios, Optional.ofNullable(active.get(bios.getId())).orElse(lastClosed.get(bios.getId())))));
    }

    private BiosFirmwareCollectionStatusResponse statusOf(BoardBIOS bios, BiosCollection shown) {
        return new BiosFirmwareCollectionStatusResponse(
                eligibility.firmwarePanelBlock(bios).orElse(null),
                guard.inUseReason(bios.getId()).orElse(null),
                shown == null ? null : shownOf(shown));
    }

    private static Shown shownOf(BiosCollection collection) {
        boolean needsReview = collection.isNeedsReview();
        return new Shown(
                collection.getStage().getLabel(),
                collection.isRunning(),
                collection.getOutcome() == BiosCollectionOutcome.SUCCEEDED,
                collection.getOutcome() == BiosCollectionOutcome.FAILED,
                needsReview,
                collection.getGuestServer().getId(),
                collection.getGuestServer().displayLabel(),
                collection.getFinishedAt() != null ? collection.getFinishedAt() : collection.getStartedAt(),
                collection.closedSentence().orElse(null),
                needsReview ? BiosCollectionOutcome.REVIEW_NEXT_STEP : null);
    }
}
