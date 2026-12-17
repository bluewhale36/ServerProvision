package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialUploadFormResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialsResponse;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialBlock;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.entity.BiosMaterialRow;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialSummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.domain.BiosMenuCoverage;
import com.example.serverprovision.provisioning.domain.BiosAttributeControl;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import com.example.serverprovision.provisioning.service.BiosSetupLoader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/** BIOS 펌웨어 목록 셋째 칸의 'BIOS 자료' 행. 버튼의 비활성 사유는 올리기와 지우기 서버 가드와 같은 {@link BiosMaterialPolicy} 다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BiosMaterialQueryService {

    /** 두 자료를 함께 읽지 못한 펌웨어의 대조 줄. 자료를 올리는 버튼이 같은 칸의 동작 줄에 있다. */
    static final String UNREADABLE_NOTE = "BIOS 자료를 읽을 수 없습니다. 자료를 다시 올려야 합니다.";

    private final BoardModelRepository boardModelRepository;
    private final BiosRepository biosRepository;
    private final BiosRegistrySnapshotRepository registryRepository;
    private final BiosSetupDataSnapshotRepository setupDataRepository;
    private final BiosSetupLoader loader;
    private final BiosFirmwareUseProbe firmwareUseProbe;

    /** 두 자료 행의 id 로 찾는 대조 문장. 행은 불변이라 한 번 만든 문장을 다시 쓴다. */
    private final Map<String, List<String>> coverageNotes = new ConcurrentHashMap<>();

    /** 목록에 그려지는 펌웨어마다 자료 행을 만든다. 휴지통 펌웨어는 자료를 다루지 않으므로 빠진다. */
    @Transactional(readOnly = true)
    public Map<Long, BiosMaterialsResponse> forFirmwares(Collection<Long> boardBiosIds, Collection<Role> roles) {
        Optional<BiosMaterialBlock> permission = BiosMaterialPolicy.manageBlock(roles);
        Map<Long, BiosRegistrySummary> registries =
                byOwner(registryRepository.findByBoardBios_IdIn(boardBiosIds, BiosRegistrySummary.class));
        Map<Long, BiosSetupDataSummary> menus =
                byOwner(setupDataRepository.findByBoardBios_IdIn(boardBiosIds, BiosSetupDataSummary.class));
        return biosRepository.findAllById(boardBiosIds).stream()
                .filter(bios -> !bios.isDeleted())
                .collect(Collectors.toMap(BoardBIOS::getId, bios -> responseOf(bios, permission,
                        registries.get(bios.getId()), menus.get(bios.getId()))));
    }

    /**
     * 자료를 올리는 화면. 휴지통이거나 없는 펌웨어는 404, 관리자가 아니면 403, 승인된 펌웨어는 409 다.
     * 올리기 요청과 같은 판정이라 제출하면 반드시 거절될 화면은 열리지 않는다. 목록의 버튼이 먼저 막는다.
     */
    @Transactional(readOnly = true)
    public BiosMaterialUploadFormResponse uploadForm(Long boardId, Long biosId, Collection<Role> roles) {
        BoardModel board = boardModelRepository.findByIdAndIsDeletedFalse(boardId)
                .orElseThrow(() -> new BoardModelNotFoundException(boardId));
        BoardBIOS bios = biosRepository.findByIdAndBoardModel_Id(biosId, boardId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new BiosNotFoundException(boardId, biosId));
        firmwareUseProbe.inUseReason(biosId).ifPresent(reason -> {
            throw new BiosFirmwareInUseException(reason);
        });
        BiosMaterialPolicy.manageBlock(roles)
                .or(() -> BiosMaterialPolicy.uploadConflictForEveryKind(bios, originOf(registryRepository, biosId),
                        originOf(setupDataRepository, biosId)))
                .ifPresent(block -> {
                    throw block.toException();
                });
        return new BiosMaterialUploadFormResponse(board.getId(), bios.getId(),
                board.getVendor().getDisplayName() + " " + board.getModelName() + " " + bios.getVersion());
    }

    private BiosMaterialsResponse responseOf(BoardBIOS bios, Optional<BiosMaterialBlock> permission,
                                             BiosRegistrySummary registry, BiosSetupDataSummary menu) {
        // 다른 작업이 이 펌웨어를 쓰는 동안에는 올리기와 지우기가 모두 막힌다. 서버의 가드(BiosMaterialCommandService)와 같은 판정이다.
        Optional<String> inUse = firmwareUseProbe.inUseReason(bios.getId());
        Optional<String> manageBlock = inUse.or(() -> permission.map(BiosMaterialBlock::message));
        String uploadBlock = manageBlock
                .or(() -> BiosMaterialPolicy.uploadConflictForEveryKind(bios, originOf(registry), originOf(menu))
                        .map(BiosMaterialBlock::message))
                .orElse(null);
        return new BiosMaterialsResponse(bios.getId(),
                cellOf(BiosMaterialKind.REGISTRY, bios, manageBlock, registry,
                        registry == null ? null : "속성 " + registry.getAttributeCount() + "개"),
                cellOf(BiosMaterialKind.SETUP_DATA, bios, manageBlock, menu,
                        menu == null ? null : "페이지 " + menu.getPageCount() + "개"),
                uploadBlock, coverageOf(bios, registry, menu));
    }

    private static BiosMaterialOrigin originOf(BiosMaterialSummary row) {
        return row == null ? null : row.getOrigin();
    }

    private static BiosMaterialOrigin originOf(BiosMaterialRepository<? extends BiosMaterialRow> repository, Long biosId) {
        return repository.findByBoardBios_Id(biosId).map(BiosMaterialRow::getOrigin).orElse(null);
    }

    private static BiosMaterialsResponse.Cell cellOf(BiosMaterialKind kind, BoardBIOS bios,
                                                     Optional<String> manageBlock, BiosMaterialSummary row,
                                                     String countLabel) {
        if (row == null) {
            return null;
        }
        boolean address = row.getSourceBmcIp() != null;
        String source = address ? row.getSourceBmcIp().value() : row.getUploadedBy();
        boolean deletable = manageBlock.isEmpty() && BiosMaterialPolicy.deleteConflict(bios, row.getOrigin()).isEmpty();
        return new BiosMaterialsResponse.Cell(kind.pathSegment(),
                row.getOrigin().badge(row.getCapturedAt(), null), source, address, countLabel, deletable);
    }

    /** 메뉴 XML 에 놓인 속성과 속성 JSON 을 견준 줄 목록. 두 자료가 모두 있을 때만 만들고, 아니면 빈 목록이다. */
    private List<String> coverageOf(BoardBIOS bios, BiosMaterialSummary registry, BiosMaterialSummary menu) {
        if (registry == null || menu == null) {
            return List.of();
        }
        return coverageNotes.computeIfAbsent(registry.getId() + ":" + menu.getId(), key -> coverageNote(bios, registry, menu));
    }

    /**
     * 두 자료를 함께 읽지 못하면 그 사실을 한 줄로 낸다. 예외로 두면 한 펌웨어의 자료 때문에 목록 전체가 열리지 않는다.
     * 그 자료를 지우거나 다시 올릴 버튼이 이 목록에만 있어, 목록이 열려야 되돌릴 수 있다.
     */
    private List<String> coverageNote(BoardBIOS bios, BiosMaterialSummary registry, BiosMaterialSummary menu) {
        try {
            BiosSetupMenu parsed = loader.load(bios.getBoardModel().getModelName(),
                    registryRepository.findById(registry.getId()).orElseThrow(),
                    setupDataRepository.findById(menu.getId()).orElseThrow());
            return coverageLines(parsed.coverage());
        } catch (BiosResourceLoadException unreadable) {
            log.warn("[bios-material] BIOS 자료를 읽을 수 없습니다. biosId={}, 사유={}", bios.getId(), unreadable.getMessage());
            return List.of(UNREADABLE_NOTE);
        }
    }

    private static <P extends BiosMaterialSummary> Map<Long, P> byOwner(List<P> rows) {
        return rows.stream().collect(Collectors.toMap(row -> row.getBoardBios().getId(), Function.identity(), (a, b) -> a));
    }

    /** 편집 화면에서 설정이 서는 자리를 센 줄 목록. 편집 화면에 보이지 않는 설정과 속성 JSON 에 없는 설정은 있을 때만 적는다. */
    static List<String> coverageLines(BiosMenuCoverage coverage) {
        List<String> lines = new ArrayList<>(List.of(
                "메뉴 XML 에 놓인 속성 " + coverage.placed() + "개",
                "편집 화면에 덧붙이는 속성 " + coverage.appended() + "개"));
        if (coverage.unplaced() > 0) {
            lines.add("편집 화면에 보이지 않는 속성 " + coverage.unplaced() + "개");
        }
        if (coverage.missingFromRegistry() > 0) {
            lines.add("속성 JSON 에 없는 속성 " + coverage.missingFromRegistry() + "개");
        }
        return List.copyOf(lines);
    }
}
