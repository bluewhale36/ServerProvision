package com.example.serverprovision.execution.collection.service;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * BIOS 자료 수집이 서버와 펌웨어의 조작을 막는지를 답한다. 서버의 가드와 화면의 비활성 사유가 이 답을 함께 쓴다.
 * 판정의 재료는 그 서버의 가장 최근 수집 한 건이다.
 */
@Component
@RequiredArgsConstructor
public class BiosCollectionGuard implements BiosFirmwareUseProbe {

    static final String FIRMWARE_IN_USE = "이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
    static final String BOARD_IN_USE = "이 메인보드의 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";

    private final BiosCollectionRepository collectionRepository;

    @Transactional(readOnly = true)
    public Optional<ServerCollectionBlock> serverBlock(UUID guestServerId) {
        return collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(guestServerId).map(BiosCollectionGuard::blockOf);
    }

    /** 할당, 개시, 새 수집을 막는 사유. */
    @Transactional(readOnly = true)
    public Optional<String> assignAndStartBlockReason(UUID guestServerId) {
        return serverBlock(guestServerId).map(ServerCollectionBlock::getMessage);
    }

    /** 전원 조작과 회수를 막는 사유. 수집이 진행 중일 때만 막는다. */
    @Transactional(readOnly = true)
    public Optional<String> powerAndRecallBlockReason(UUID guestServerId) {
        return serverBlock(guestServerId)
                .filter(ServerCollectionBlock::isBlockingPowerAndRecall)
                .map(ServerCollectionBlock::getMessage);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> inUseReason(Long biosId) {
        return collectionRepository.findByActiveBiosId(biosId).map(collection -> FIRMWARE_IN_USE);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> boardInUseReason(Long boardModelId) {
        return collectionRepository.existsActiveOnBoard(boardModelId) ? Optional.of(BOARD_IN_USE) : Optional.empty();
    }

    private static ServerCollectionBlock blockOf(BiosCollection latest) {
        if (latest.isRunning()) {
            return ServerCollectionBlock.IN_PROGRESS;
        }
        return latest.isLockedFailure() ? ServerCollectionBlock.LOCKED_BY_FAILURE : null;
    }
}
