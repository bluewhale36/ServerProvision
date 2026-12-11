package com.example.serverprovision.execution.collection.service;

import com.example.serverprovision.execution.collection.dto.request.BiosCollectionServerPickerRequest;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse.CandidateResponse;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse.CurrentResponse;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse.FirmwareLink;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionServerPickerResponse;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionServerPickerResponse.ServerRow;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionEntry;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.collection.exception.BiosCollectionForbiddenException;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.dto.request.ServerListQuery;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.execution.repository.GuestServerSpecifications;
import com.example.serverprovision.execution.vo.ServerScope;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 서버 상세가 그릴 BIOS 자료 수집의 판을 만든다. 버튼의 표시와 막힌 사유는 시작 가드와 같은 판정에서 온다. */
@Service
@RequiredArgsConstructor
public class BiosCollectionQueryService {

    private final GuestServerRepository guestServerRepository;
    private final BiosCollectionRepository collectionRepository;
    private final BiosCollectionEligibility eligibility;
    private final BiosRepository biosRepository;

    @Transactional(readOnly = true)
    public BiosCollectionPanelResponse panelOf(UUID guestServerId, Collection<Role> roles) {
        GuestServer server = guestServerRepository.findById(guestServerId)
                .orElseThrow(() -> new GuestServerNotFoundException(guestServerId));
        boolean collector = BiosAction.COLLECT.allows(roles) && eligibility.offeredOn(server);
        List<BoardBIOS> firmwares = collector ? eligibility.candidatesFor(server) : List.of();
        boolean offered = !firmwares.isEmpty();
        return new BiosCollectionPanelResponse(
                offered,
                offered ? eligibility.serverBlocks(server) : List.of(),
                firmwares.stream().map(bios -> candidateOf(server, bios)).toList(),
                collector,
                collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(guestServerId)
                        .map(BiosCollectionQueryService::currentOf).orElse(null));
    }

    private CandidateResponse candidateOf(GuestServer server, BoardBIOS bios) {
        return new CandidateResponse(bios.getId(), bios.getName(), bios.getVersion(),
                eligibility.firmwareBlock(server, bios, BiosCollectionEntry.SERVER_OVERVIEW).orElse(null));
    }

    /**
     * 펌웨어 칸의 서버 고르기 창. 그 메인보드의 개시 전 서버 가운데 조회 조건에 맞는 것을 싣는다. 고를 수 있는 서버가 먼저고,
     * 고를 수 없는 서버는 그 뒤에 사유와 함께 싣는다. 각 묶음 안에서는 최근에 등록한 것이 먼저다.
     * 펌웨어가 수집할 수 없는 상태면 서버 줄 없이 그 사유만 싣는다.
     */
    @Transactional(readOnly = true)
    public BiosCollectionServerPickerResponse serverPickerOf(Long boardId, Long biosId,
                                                             BiosCollectionServerPickerRequest request,
                                                             Collection<Role> roles) {
        if (!BiosAction.COLLECT.allows(roles)) {
            throw new BiosCollectionForbiddenException();
        }
        BoardBIOS bios = biosRepository.findByIdAndBoardModel_Id(biosId, boardId)
                .orElseThrow(() -> new BiosNotFoundException(boardId, biosId));
        Optional<String> firmwareBlock = eligibility.firmwareOwnBlock(bios, BiosCollectionEntry.FIRMWARE_PANEL);
        if (firmwareBlock.isPresent()) {
            return new BiosCollectionServerPickerResponse(bios.isApproved(), firmwareBlock.get(), 0, List.of());
        }
        List<ServerRow> servers = serversOf(request.toListQuery(boardId)).stream().map(this::serverRowOf)
                .filter(row -> !request.isSelectableOnly() || row.selectable())
                .sorted(Comparator.comparing(row -> !row.selectable())).toList();
        return new BiosCollectionServerPickerResponse(bios.isApproved(), null, candidateCountOf(boardId), servers);
    }

    /** 목록 조건에 맞는 서버. 회수된 서버는 빠진다. 최근에 등록한 것이 먼저다. */
    private List<GuestServer> serversOf(ServerListQuery query) {
        return guestServerRepository.findAll(GuestServerSpecifications.of(query, ServerScope.ALL),
                Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    /** 검색어, 기간, 수집 가능 여부를 걸지 않고 센 그 메인보드의 개시 전 서버 수. */
    private long candidateCountOf(Long boardId) {
        ServerListQuery unfiltered = BiosCollectionServerPickerRequest.none().toListQuery(boardId);
        return guestServerRepository.count(GuestServerSpecifications.of(unfiltered, ServerScope.ALL));
    }

    private ServerRow serverRowOf(GuestServer server) {
        return new ServerRow(server.getId(), server.getName(), server.getSerialNumber(),
                server.getSystemUUID().toString(), server.getCreatedAt(),
                eligibility.firstServerBlock(server).orElse(null));
    }

    private static CurrentResponse currentOf(BiosCollection collection) {
        BoardBIOS bios = collection.getBios();
        return new CurrentResponse(
                collection.getId(),
                collection.getFirmwareName(),
                collection.getTargetVersion(),
                collection.getRequestedBy(),
                collection.getStage().getLabel(),
                collection.isRunning(),
                collection.getOutcome() == BiosCollectionOutcome.SUCCEEDED,
                collection.getOutcome() == BiosCollectionOutcome.FAILED,
                collection.isNeedsReview(),
                collection.isLockedFailure(),
                collection.isRetryable(),
                collection.closedSentence().orElse(null),
                collection.isNeedsReview() ? BiosCollectionOutcome.REVIEW_NEXT_STEP : null,
                bios == null ? null : new FirmwareLink(bios.getBoardModel().getId(), bios.getId()),
                collection.getStartedAt(),
                collection.getFinishedAt());
    }
}
