package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import com.example.serverprovision.provisioning.service.BiosSetupLoader;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * BIOS 펌웨어의 자료(속성 JSON 과 메뉴 XML)를 메뉴로 연다. 자료의 주인은 BIOS 펌웨어다.
 * 템플릿의 편집 화면, 상세, 저장 검증은 기준 펌웨어의 자료를 열고, 호환 판정과 할당, 개시의 판정은 견줄 펌웨어의 자료를 연다.
 * 다른 펌웨어의 자료로 대신하지 않는다.
 * 자료를 해석하지 못한 것은 조회의 실패이지 트랜잭션의 실패가 아니라서 롤백 사유에서 뺀다. 빼지 않으면 그 예외를 받아 사유로
 * 바꾸는 판정이 있어도 부른 쪽의 트랜잭션이 롤백 전용으로 표시되어, 서버 상세와 굽기 워커가 커밋할 때 실패한다.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true, noRollbackFor = BiosResourceLoadException.class)
public class BiosRegistryResolver {

    private final BiosRegistrySnapshotRepository registryRepository;
    private final BiosSetupDataSnapshotRepository setupDataRepository;
    private final BiosSetupLoader loader;

    /** 그 펌웨어의 자료. 자료를 열 수 없으면 {@link BiosCatalogNotFoundException} 이다. 호출자는 자격을 먼저 본다. */
    public ResolvedBiosRegistry resolve(BoardBIOS bios) {
        return materialsOf(bios)
                .orElseThrow(() -> BiosCatalogNotFoundException.notSelectable(BiosTemplateFirmwareBlock.NO_MATERIAL));
    }

    /** 그 펌웨어의 자료 두 가지가 모두 있으면 메뉴를 만든다. 하나라도 없으면 빈 값이다. */
    public Optional<ResolvedBiosRegistry> materialsOf(BoardBIOS bios) {
        Optional<BiosRegistrySnapshot> registry = registryRepository.findByBoardBios_Id(bios.getId());
        Optional<BiosSetupDataSnapshot> menuRow = setupDataRepository.findByBoardBios_Id(bios.getId());
        if (registry.isEmpty() || menuRow.isEmpty()) {
            return Optional.empty();
        }
        BiosSetupMenu menu = loader.load(bios.getBoardModel().getModelName(), registry.get(), menuRow.get());
        return Optional.of(ResolvedBiosRegistry.of(menu, BiosVersion.of(bios.getVersion()), registry.get().originBadge()));
    }

    /** 자료 두 가지가 모두 있는가. 본문을 읽지 않고 본다. */
    public boolean hasMaterials(BoardBIOS bios) {
        return registryRepository.existsByBoardBios_Id(bios.getId())
                && setupDataRepository.existsByBoardBios_Id(bios.getId());
    }
}
