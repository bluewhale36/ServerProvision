package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** BIOS 펌웨어 승인 전제가 묻는 자료 유무와 읽을 수 있는지. 속성 JSON 과 메뉴 XML 이 모두 있어야 있다고 답한다. */
@Component
@RequiredArgsConstructor
public class BiosMaterialPresenceImpl implements BiosMaterialPresence {

    private final BiosRegistrySnapshotRepository registryRepository;
    private final BiosSetupDataSnapshotRepository setupDataRepository;
    private final BiosRegistryResolver registryResolver;

    @Override
    @Transactional(readOnly = true)
    public boolean hasBoth(Long boardBiosId) {
        return registryRepository.existsByBoardBios_Id(boardBiosId)
                && setupDataRepository.existsByBoardBios_Id(boardBiosId);
    }

    @Override
    public boolean areUnreadable(BoardBIOS bios) {
        return registryResolver.hasUnreadableMaterials(bios);
    }
}
