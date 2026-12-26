package com.example.serverprovision.execution.collection.service;

import com.example.serverprovision.execution.collection.enums.BiosCollectionEntry;
import com.example.serverprovision.execution.collection.spi.BiosCollectionImagePort;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.DiscoveryStage;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.vo.StartNetworkBlock;
import com.example.serverprovision.execution.service.StartNetworkPolicy;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * BIOS 자료 수집을 시작할 수 있는지를 서버와 펌웨어로 나눠 판정한다.
 * 화면의 버튼 표시와 비활성 사유, 서버의 시작 가드가 같은 메서드를 부른다.
 */
@Component
@RequiredArgsConstructor
public class BiosCollectionEligibility {

    static final String DECOMMISSIONED = "회수된 서버에서는 BIOS 자료 수집을 할 수 없습니다.";
    static final String STARTED = "프로비저닝을 개시한 서버에서는 BIOS 자료 수집을 할 수 없습니다.";
    static final String FAILED = "실패 상태의 서버에서는 BIOS 자료 수집을 할 수 없습니다.";
    static final String NOT_DIAGNOSED = "진단 수집이 끝나지 않았습니다.";
    static final String NO_BMC = "BMC 주소가 수집되지 않았습니다.";
    static final String UNSUPPORTED = "이 서버의 BMC 로는 펌웨어를 원격으로 구울 수 없습니다.";
    static final String OTHER_BOARD = "이 서버의 메인보드에 등록된 펌웨어가 아닙니다.";
    static final String TRASHED = "휴지통에 있는 펌웨어입니다.";
    static final String DISABLED = "비활성인 펌웨어입니다.";
    static final String FILE_UNUSABLE = "펌웨어 파일을 사용할 수 없습니다. BIOS 파일 관리에서 파일과 무결성 표식을 확인해야 합니다.";

    private final ProvisioningProgressRepository progressRepository;
    private final GuestServerDetailRepository detailRepository;
    private final BiosRepository biosRepository;
    private final StartNetworkPolicy startNetworkPolicy;
    private final List<FirmwareUpdateProvider> providers;
    private final BiosCollectionImagePort imagePort;
    private final BiosCollectionGuard guard;

    /** 이 서버가 수집의 대상이 될 수 있는 상태인가. 회수됐거나 개시한 서버에는 버튼을 두지 않는다. */
    @Transactional(readOnly = true)
    public boolean offeredOn(GuestServer server) {
        return server.getDecommissionedAt() == null && !startedOrMissing(server);
    }

    /** 서버 쪽에서 수집을 막는 사유 전부. 비어 있으면 시작할 수 있다. */
    @Transactional(readOnly = true)
    public List<String> serverBlocks(GuestServer server) {
        if (server.getDecommissionedAt() != null) {
            return List.of(DECOMMISSIONED);
        }
        if (startedOrMissing(server)) {
            return List.of(STARTED);
        }
        List<String> reasons = new ArrayList<>();
        if (progressOf(server).map(ProvisioningProgress::isFailed).orElse(false)) {
            reasons.add(FAILED);
        }
        GuestServerDetail detail = detailRepository.findByServerIdWithBoardModel(server.getId()).orElse(null);
        if (detail == null || detail.getDiscoveryStage() != DiscoveryStage.DIAGNOSTIC_ENRICHED) {
            reasons.add(NOT_DIAGNOSED);
        } else if (detail.getBmcIp() == null) {
            reasons.add(NO_BMC);
        } else if (providers.stream().noneMatch(provider -> provider.supports(server, detail))) {
            reasons.add(UNSUPPORTED);
        }
        startNetworkPolicy.blocksOf(server.getId()).stream().map(StartNetworkBlock::message).forEach(reasons::add);
        guard.assignAndStartBlockReason(server.getId()).ifPresent(reasons::add);
        return reasons;
    }

    /** 이 서버의 메인보드에 등록된, 휴지통이 아닌 미승인 BIOS 펌웨어. 서버 개요의 고르기 창에 나온다. */
    @Transactional(readOnly = true)
    public List<BoardBIOS> candidatesFor(GuestServer server) {
        return boardModelIdOf(server)
                .map(biosRepository::findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc)
                .orElse(List.of())
                .stream().filter(bios -> !bios.isApproved()).toList();
    }

    /** 그 서버에 그 펌웨어로 수집을 시작하는 것을 펌웨어 쪽에서 막는 사유. 없으면 빈 값. 시작 가드가 본다. */
    @Transactional(readOnly = true)
    public Optional<String> firmwareBlock(GuestServer server, BoardBIOS bios, BiosCollectionEntry entry) {
        return boardBlock(server, bios).or(() -> firmwareOwnBlock(bios, entry));
    }

    /** 서버를 정하기 전에 펌웨어만으로 내는 사유 전부. 펌웨어 칸의 고르기 창이 서버 줄을 그리기 전에 본다. */
    @Transactional(readOnly = true)
    public Optional<String> firmwareOwnBlock(BoardBIOS bios, BiosCollectionEntry entry) {
        return stateBlock(bios)
                .or(() -> entry.approvedBlock(bios))
                .or(() -> fileBlock(bios))
                .or(() -> guard.inUseReason(bios.getId()));
    }

    /** 파일을 열지 않고 아는 사유. 펌웨어 목록 화면이 펌웨어 칸의 버튼을 막을 때 본다. 파일의 사유는 창을 열 때 낸다. */
    @Transactional(readOnly = true)
    public Optional<String> firmwarePanelBlock(BoardBIOS bios) {
        return stateBlock(bios).or(() -> guard.inUseReason(bios.getId()));
    }

    /** 고르기 창에 나올 그 서버 한 줄의 사유. 서버의 시작 가드가 낼 첫 사유와 같다. */
    @Transactional(readOnly = true)
    public Optional<String> firstServerBlock(GuestServer server) {
        return serverBlocks(server).stream().findFirst();
    }

    /** 굽기 직전에 그 펌웨어를 아직 쓸 수 있는지 다시 본다. 수집이 진행되는 동안 승인은 바뀌지 않아 보지 않는다. */
    @Transactional(readOnly = true)
    public Optional<String> firmwareUsabilityBlock(GuestServer server, BoardBIOS bios) {
        return boardBlock(server, bios).or(() -> stateBlock(bios)).or(() -> fileBlock(bios));
    }

    private Optional<String> boardBlock(GuestServer server, BoardBIOS bios) {
        Long boardModelId = boardModelIdOf(server).orElse(null);
        return boardModelId != null && boardModelId.equals(bios.getBoardModel().getId())
                ? Optional.empty() : Optional.of(OTHER_BOARD);
    }

    private static Optional<String> stateBlock(BoardBIOS bios) {
        if (bios.isDeleted()) {
            return Optional.of(TRASHED);
        }
        return bios.isEnabled() ? Optional.empty() : Optional.of(DISABLED);
    }

    private Optional<String> fileBlock(BoardBIOS bios) {
        AxisResolution resolution = imagePort.resolve(bios.getId(), bios.getBoardModel().getId());
        if (resolution.isSelected()) {
            return Optional.empty();
        }
        // 갈 곳이 따로 있는 사유(내용 변경)는 그 문장으로 말한다. 그 밖에는 파일 관리 화면으로 보낸다.
        return resolution.startBlock(FirmwareAxis.BIOS.label()).or(() -> Optional.of(FILE_UNUSABLE));
    }

    private boolean startedOrMissing(GuestServer server) {
        return progressOf(server).map(ProvisioningProgress::isStarted).orElse(true);
    }

    private Optional<ProvisioningProgress> progressOf(GuestServer server) {
        return progressRepository.findByGuestServer_Id(server.getId());
    }

    private Optional<Long> boardModelIdOf(GuestServer server) {
        return detailRepository.findByServerIdWithBoardModel(server.getId())
                .map(GuestServerDetail::getBoardModel)
                .map(board -> board.getId());
    }
}
