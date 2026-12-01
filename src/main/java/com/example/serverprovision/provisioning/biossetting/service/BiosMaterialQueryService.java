package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialUploadFormResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialsResponse;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialBlock;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialSummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.domain.BiosAttributeControl;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.service.BiosSetupLoader;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/** BIOS 펌웨어 목록 셋째 칸의 'BIOS 자료' 행. 버튼의 비활성 사유는 올리기와 지우기 서버 가드와 같은 {@link BiosMaterialPolicy} 다. */
@Service
@RequiredArgsConstructor
public class BiosMaterialQueryService {

    private final BoardModelRepository boardModelRepository;
    private final BiosRepository biosRepository;
    private final BiosRegistrySnapshotRepository registryRepository;
    private final BiosSetupDataSnapshotRepository setupDataRepository;
    private final BiosSetupLoader loader;

    /** 두 자료 행의 id 로 찾는 대조 문장. 행은 불변이라 한 번 만든 문장을 다시 쓴다. */
    private final Map<String, String> coverageNotes = new ConcurrentHashMap<>();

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
        BiosMaterialPolicy.manageBlock(roles).or(() -> BiosMaterialPolicy.uploadConflict(bios, null)).ifPresent(block -> {
            throw block.toException();
        });
        return new BiosMaterialUploadFormResponse(board.getId(), bios.getId(),
                board.getVendor().getDisplayName() + " " + board.getModelName() + " " + bios.getVersion());
    }

    private BiosMaterialsResponse responseOf(BoardBIOS bios, Optional<BiosMaterialBlock> permission,
                                             BiosRegistrySummary registry, BiosSetupDataSummary menu) {
        String uploadBlock = permission.or(() -> BiosMaterialPolicy.uploadConflict(bios, null))
                .map(BiosMaterialBlock::message).orElse(null);
        return new BiosMaterialsResponse(bios.getId(),
                cellOf(BiosMaterialKind.REGISTRY, bios, permission, registry,
                        registry == null ? null : "속성 " + registry.getAttributeCount() + "개"),
                cellOf(BiosMaterialKind.SETUP_DATA, bios, permission, menu,
                        menu == null ? null : "페이지 " + menu.getPageCount() + "개"),
                uploadBlock, coverageOf(bios, registry, menu));
    }

    private static BiosMaterialsResponse.Cell cellOf(BiosMaterialKind kind, BoardBIOS bios,
                                                     Optional<BiosMaterialBlock> permission, BiosMaterialSummary row,
                                                     String countLabel) {
        if (row == null) {
            return null;
        }
        boolean address = row.getSourceBmcIp() != null;
        String source = address ? row.getSourceBmcIp().value() : row.getUploadedBy();
        boolean deletable = permission.or(() -> BiosMaterialPolicy.deleteConflict(bios, row.getOrigin())).isEmpty();
        return new BiosMaterialsResponse.Cell(kind.pathSegment(),
                row.getOrigin().badge(row.getCapturedAt(), null), source, address, countLabel, deletable);
    }

    /** 메뉴 XML 에 놓인 속성과 속성 JSON 을 견준 한 줄. 두 자료가 모두 있을 때만 만든다. */
    private String coverageOf(BoardBIOS bios, BiosMaterialSummary registry, BiosMaterialSummary menu) {
        if (registry == null || menu == null) {
            return null;
        }
        return coverageNotes.computeIfAbsent(registry.getId() + ":" + menu.getId(), key -> {
            BiosSetupMenu parsed = loader.load(bios.getBoardModel().getModelName(),
                    registryRepository.findById(registry.getId()).orElseThrow(),
                    setupDataRepository.findById(menu.getId()).orElseThrow());
            Set<BiosAttributeName> placed = parsed.pages().values().stream()
                    .flatMap(page -> page.controls().stream())
                    .filter(BiosAttributeControl.class::isInstance)
                    .map(control -> ((BiosAttributeControl) control).name())
                    .collect(Collectors.toSet());
            long onlyInRegistry = parsed.registry().keySet().stream().filter(name -> !placed.contains(name)).count();
            long unknown = placed.stream().filter(name -> !parsed.registry().containsKey(name)).count();
            String note = "메뉴 XML 에 놓인 속성 " + (placed.size() - unknown) + "개, 속성 JSON 에만 있는 속성 " + onlyInRegistry + "개";
            return unknown == 0 ? note : note + ", 속성 JSON 에 없는 속성 " + unknown + "개";
        });
    }

    private static <P extends BiosMaterialSummary> Map<Long, P> byOwner(List<P> rows) {
        return rows.stream().collect(Collectors.toMap(row -> row.getBoardBios().getId(), Function.identity(), (a, b) -> a));
    }
}
