package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.management.bios.spi.BiosCompatibleTemplateAdder;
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
    private final BiosCompatibleTemplateAdder compatibleTemplateAdder;
    private final Clock clock;

    /**
     * 승인하고, 고른 BIOS 세팅 템플릿에 이 펌웨어를 호환 펌웨어로 더한다. 한 트랜잭션이다.
     * 템플릿 하나라도 더하지 못하면 예외가 그대로 나가 승인까지 되돌려진다.
     *
     * @param templateIds 승인 창에서 고른 템플릿. 비어 있으면 승인만 한다
     * @return 호환 펌웨어로 새로 더한 템플릿 수
     */
    @Transactional
    public int approve(Long boardId, Long biosId, Collection<Long> templateIds, Collection<Role> roles, String actor) {
        BoardBIOS bios = permittedBios(boardId, biosId, roles);
        policy.approveBlock(bios).ifPresent(block -> {
            throw new BiosFirmwareApprovalRejectedException(block);
        });
        bios.approve(actor, LocalDateTime.now(clock));
        int added = templateIds.isEmpty() ? 0 : compatibleTemplateAdder.addCompatible(bios, templateIds);
        log.info("[bios] BIOS 펌웨어 승인 : biosId={}, version={}, actor={}, 호환으로 추가한 템플릿 {}개",
                biosId, bios.getVersion(), actor, added);
        return added;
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
        policy.inUseBlock(bios).ifPresent(reason -> {
            throw new com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException(reason);
        });
        return bios;
    }
}
