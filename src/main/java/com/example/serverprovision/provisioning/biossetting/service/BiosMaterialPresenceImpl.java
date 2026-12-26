package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.marker.ContentAcceptHistory;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

/** BIOS 펌웨어 승인 전제가 묻는 자료 유무, 지금 내용의 것인지, 읽을 수 있는지. 속성 JSON 과 메뉴 XML 이 모두 있어야 있다고 답한다. */
@Component
@RequiredArgsConstructor
public class BiosMaterialPresenceImpl implements BiosMaterialPresence {

    private final BiosRegistrySnapshotRepository registryRepository;
    private final BiosSetupDataSnapshotRepository setupDataRepository;
    private final BiosRegistryResolver registryResolver;
    private final ContentAcceptHistory acceptHistory;
    private final Clock clock;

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

    @Override
    @Transactional(readOnly = true)
    public boolean predateAcceptedContent(Long boardBiosId) {
        // 받은 때는 서버 시간대의 시각으로 저장되므로 수용 시각을 같은 시간대로 옮겨 견준다.
        return acceptHistory.lastAcceptedAt(ResourceType.BIOS_BUNDLE, boardBiosId)
                .map(at -> LocalDateTime.ofInstant(at, clock.getZone()))
                .filter(at -> registryRepository.existsByBoardBios_IdAndCapturedAtBefore(boardBiosId, at)
                        || setupDataRepository.existsByBoardBios_IdAndCapturedAtBefore(boardBiosId, at))
                .isPresent();
    }
}
