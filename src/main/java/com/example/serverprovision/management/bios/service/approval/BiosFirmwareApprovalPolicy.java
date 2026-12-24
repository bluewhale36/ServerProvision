package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Optional;

/**
 * BIOS 펌웨어 승인과 승인 취소의 판정. 셋째 칸 버튼의 비활성 사유와 서버의 403, 409 가 이 메서드들을 함께 부른다.
 * 승인 순서는 이미 승인, 휴지통, 비활성, 자료 두 가지, 그 자료가 지금 내용의 것인지, 읽을 수 있는지다.
 * 읽을 수 없는 자료로 승인하면 템플릿의 기준으로 고를 수 없고, 자료를 다시 올리려면 승인부터 취소해야 한다.
 */
@Component
@RequiredArgsConstructor
public class BiosFirmwareApprovalPolicy {

    private final BiosMaterialPresence materials;
    private final com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe firmwareUseProbe;

    /** 최고 관리자가 아니면 그 사유. */
    public Optional<String> permissionBlock(Collection<Role> roles) {
        return BiosAction.APPROVAL_CHANGE.blockReason(roles);
    }

    public Optional<BiosFirmwareApprovalBlock> approveBlock(BoardBIOS bios) {
        if (bios.isApproved()) {
            return Optional.of(BiosFirmwareApprovalBlock.ALREADY_APPROVED);
        }
        if (bios.isDeleted()) {
            return Optional.of(BiosFirmwareApprovalBlock.TRASHED);
        }
        if (!bios.isEnabled()) {
            return Optional.of(BiosFirmwareApprovalBlock.DISABLED);
        }
        if (!materials.hasBoth(bios.getId())) {
            return Optional.of(BiosFirmwareApprovalBlock.MATERIALS_MISSING);
        }
        if (materials.predateAcceptedContent(bios.getId())) {
            return Optional.of(BiosFirmwareApprovalBlock.MATERIALS_STALE);
        }
        if (materials.areUnreadable(bios)) {
            return Optional.of(BiosFirmwareApprovalBlock.MATERIALS_UNREADABLE);
        }
        return Optional.empty();
    }

    public Optional<BiosFirmwareApprovalBlock> revokeBlock(BoardBIOS bios) {
        return bios.isApproved() ? Optional.empty() : Optional.of(BiosFirmwareApprovalBlock.NOT_APPROVED);
    }

    /** 지금 상태에서 할 수 있는 동작(승인 또는 승인 취소)을 막는 사유. 권한이 먼저다. 셋째 칸 버튼이 이것을 본다. */
    public Optional<String> actionBlock(BoardBIOS bios, Collection<Role> roles) {
        return permissionBlock(roles)
                .or(() -> inUseBlock(bios))
                .or(() -> (bios.isApproved() ? revokeBlock(bios) : approveBlock(bios))
                        .map(BiosFirmwareApprovalBlock::message));
    }

    /** 다른 작업이 이 펌웨어를 쓰고 있어 승인 상태를 바꿀 수 없는 사유. */
    public Optional<String> inUseBlock(BoardBIOS bios) {
        return firmwareUseProbe.inUseReason(bios.getId());
    }
}
