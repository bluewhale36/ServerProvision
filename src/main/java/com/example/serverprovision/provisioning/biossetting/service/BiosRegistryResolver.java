package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.BoardBiosCatalog;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.service.BiosSetupLoader;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * "이 보드의 BIOS 자료" 를 고른다. 자료의 주인은 BIOS 펌웨어이고, 편집 화면과 상세, 템플릿 저장은 그 보드의 굽기 목표 펌웨어의
 * 자료를 쓴다. 굽기 목표는 승인된 펌웨어뿐이고 승인된 펌웨어는 자료 두 가지를 모두 갖고 있어, 다른 펌웨어의 자료로 대신하지 않는다.
 */
@Component
@RequiredArgsConstructor
public class BiosRegistryResolver {

    private final BiosRegistrySnapshotRepository registryRepository;
    private final BiosSetupDataSnapshotRepository setupDataRepository;
    private final BiosRepository biosRepository;
    private final BiosSetupLoader loader;

    /** 편집 화면, 상세, 템플릿 저장: 그 보드의 굽기 목표 펌웨어의 자료. 없으면 {@link BiosCatalogNotFoundException}. */
    @Transactional(readOnly = true)
    public ResolvedBiosRegistry resolve(BoardModel board) {
        return usableFirmware(board)
                .flatMap(bios -> load(board, bios))
                .orElseThrow(() -> new BiosCatalogNotFoundException(board.getModelName()));
    }

    /**
     * 할당 판정: 그 할당이 끝났을 때 서버가 돌릴 펌웨어의 자료. 그 펌웨어를 알 수 없으면 굽기 목표 펌웨어로 대신하고
     * 그 사실을 결과에 남긴다. 대조할 자료가 없으면 빈 값이고, 호출자는 그 할당을 막지 않는다.
     */
    @Transactional(readOnly = true)
    public Optional<ResolvedBiosRegistry> find(BoardModel board, Optional<BoardBIOS> expected) {
        if (expected.isPresent()) {
            return load(board, expected.get());
        }
        return usableFirmware(board).flatMap(bios -> load(board, bios)).map(ResolvedBiosRegistry::asSubstitute);
    }

    /**
     * 편집 화면을 열 수 있는 보드인가. 굽기 목표 펌웨어가 있고 그 자료 두 가지가 있어야 한다.
     * 보드 카드의 비활성과 편집 화면의 404 가 함께 본다.
     */
    @Transactional(readOnly = true)
    public boolean available(BoardModel board) {
        return usableFirmware(board)
                .filter(bios -> registryRepository.existsByBoardBios_Id(bios.getId())
                        && setupDataRepository.existsByBoardBios_Id(bios.getId()))
                .isPresent();
    }

    /** 그 보드의 굽기 목표 펌웨어. 순위 순으로 휴지통이 아니고 활성이고 승인된 첫 행이다. */
    private Optional<BoardBIOS> usableFirmware(BoardModel board) {
        return BoardBiosCatalog.latestUsable(
                biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(board.getId()));
    }

    /** 그 펌웨어의 자료 두 가지가 모두 있으면 메뉴를 만든다. 하나라도 없으면 빈 값이다. */
    private Optional<ResolvedBiosRegistry> load(BoardModel board, BoardBIOS bios) {
        Optional<BiosRegistrySnapshot> registry = registryRepository.findByBoardBios_Id(bios.getId());
        Optional<BiosSetupDataSnapshot> menuRow = setupDataRepository.findByBoardBios_Id(bios.getId());
        if (registry.isEmpty() || menuRow.isEmpty()) {
            return Optional.empty();
        }
        BiosSetupMenu menu = loader.load(board.getModelName(), registry.get(), menuRow.get());
        return Optional.of(ResolvedBiosRegistry.of(menu, BiosVersion.of(bios.getVersion()), registry.get().originBadge()));
    }
}
