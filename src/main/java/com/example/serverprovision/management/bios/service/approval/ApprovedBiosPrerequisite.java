package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.spi.BoardSupportPrerequisite;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** 메인보드 지원 승인의 전제: 그 보드에 승인된 BIOS 펌웨어가 하나 이상 있어야 한다. 휴지통의 펌웨어는 세지 않는다. */
@Component
@RequiredArgsConstructor
public class ApprovedBiosPrerequisite implements BoardSupportPrerequisite {

    static final String MISSING = "승인된 BIOS 펌웨어가 있어야 지원으로 승인할 수 있습니다.";

    private final BiosRepository biosRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<String> blockReason(BoardModel board) {
        boolean approved = biosRepository.findAllByBoardModel_IdAndIsDeletedFalse(board.getId()).stream()
                .anyMatch(BoardBIOS::isApproved);
        return approved ? Optional.empty() : Optional.of(MISSING);
    }
}
