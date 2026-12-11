package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.dto.response.BiosFirmwareApprovalResponse;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.vo.BiosFirmwareApproval;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * BIOS 펌웨어 목록 셋째 칸의 '승인' 행과 수정 화면의 버전 잠금. 버튼의 비활성 사유는 승인과 승인 취소의 서버 가드와
 * 같은 {@link BiosFirmwareApprovalPolicy} 다.
 */
@Service
@RequiredArgsConstructor
public class BiosFirmwareApprovalQueryService {

    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final BiosRepository biosRepository;
    private final BiosFirmwareApprovalPolicy policy;

    @Transactional(readOnly = true)
    public Map<Long, BiosFirmwareApprovalResponse> forFirmwares(Collection<Long> boardBiosIds, Collection<Role> roles) {
        return biosRepository.findAllById(boardBiosIds).stream()
                .collect(Collectors.toMap(BoardBIOS::getId, bios -> responseOf(bios, roles)));
    }

    /** 수정 화면이 버전 칸을 잠그는 사유. 승인된 펌웨어만 잠긴다. 서버 가드는 {@code BoardBIOS.update} 가 같은 판정으로 한다. */
    @Transactional(readOnly = true)
    public Optional<String> versionLockReason(Long boardId, Long biosId) {
        return biosRepository.findByIdAndBoardModel_Id(biosId, boardId)
                .orElseThrow(() -> new BiosNotFoundException(boardId, biosId))
                .lockBlock();
    }

    private BiosFirmwareApprovalResponse responseOf(BoardBIOS bios, Collection<Role> roles) {
        BiosFirmwareApproval approval = bios.getApproval();
        return new BiosFirmwareApprovalResponse(approval.getStatus().label(), bios.isApproved(),
                approval.getChangedAt() == null ? null : AT.format(approval.getChangedAt()), approval.getChangedBy(),
                policy.actionBlock(bios, roles).orElse(null));
    }
}
