package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.bios.exception.BiosFirmwareApprovalRejectedException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;

/** BIOS 펌웨어의 승인과 승인 취소. 검사 순서는 펌웨어 404, 권한 403, 상태와 전제 409 다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BiosFirmwareApprovalService {

    private final BiosRepository biosRepository;
    private final BiosFirmwareApprovalPolicy policy;
    private final Clock clock;

    @Transactional
    public void approve(Long boardId, Long biosId, Collection<Role> roles, String actor) {
        BoardBIOS bios = permittedBios(boardId, biosId, roles);
        policy.approveBlock(bios).ifPresent(block -> {
            throw new BiosFirmwareApprovalRejectedException(block);
        });
        bios.approve(actor, LocalDateTime.now(clock));
        log.info("[bios] BIOS 펌웨어 승인 : biosId={}, version={}, actor={}", biosId, bios.getVersion(), actor);
    }

    @Transactional
    public void revoke(Long boardId, Long biosId, Collection<Role> roles, String actor) {
        BoardBIOS bios = permittedBios(boardId, biosId, roles);
        policy.revokeBlock(bios).ifPresent(block -> {
            throw new BiosFirmwareApprovalRejectedException(block);
        });
        bios.revokeApproval(actor, LocalDateTime.now(clock));
        log.info("[bios] BIOS 펌웨어 승인 취소 : biosId={}, version={}, actor={}", biosId, bios.getVersion(), actor);
    }

    /** 그 보드의 펌웨어를 찾고 등급을 본다. 다른 보드의 펌웨어는 404 다. 휴지통 여부는 정책이 409 로 답한다. */
    private BoardBIOS permittedBios(Long boardId, Long biosId, Collection<Role> roles) {
        BoardBIOS bios = biosRepository.findByIdAndBoardModel_Id(biosId, boardId)
                .orElseThrow(() -> new BiosNotFoundException(boardId, biosId));
        if (policy.permissionBlock(roles).isPresent()) {
            throw new BiosAccessDeniedException(BiosAction.APPROVAL_CHANGE);
        }
        return bios;
    }
}
