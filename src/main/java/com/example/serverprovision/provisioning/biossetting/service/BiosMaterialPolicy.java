package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialBlock;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;

import java.util.Collection;
import java.util.Optional;

/**
 * BIOS 자료를 올리고 지우는 판정. BIOS 펌웨어 목록 셋째 칸의 버튼 비활성과 서버 가드가 같은 메서드를 부른다.
 * 검사 순서는 권한 403, 서비스의 형식 검사 400, 승인 잠금과 채집본 충돌 409 라서 권한과 충돌을 따로 묻는다.
 */
public final class BiosMaterialPolicy {

    private BiosMaterialPolicy() {
    }

    public static Optional<BiosMaterialBlock> manageBlock(Collection<Role> roles) {
        return BiosAction.MATERIAL_MANAGE.allows(roles) ? Optional.empty() : Optional.of(BiosMaterialBlock.NOT_ADMIN);
    }

    /** 이 펌웨어에 자료를 올리는 것을 막는 사유. 이미 있는 행의 출처가 없으면 {@code null} 을 넘긴다. */
    public static Optional<BiosMaterialBlock> uploadConflict(BoardBIOS bios, BiosMaterialOrigin existing) {
        if (bios.isApproved()) {
            return Optional.of(BiosMaterialBlock.APPROVED_LOCKED);
        }
        return existing == null || existing.replaceableBy(BiosMaterialOrigin.UPLOADED)
                ? Optional.empty() : Optional.of(BiosMaterialBlock.CAPTURED_EXISTS);
    }

    public static Optional<BiosMaterialBlock> deleteConflict(BoardBIOS bios, BiosMaterialOrigin origin) {
        if (bios.isApproved()) {
            return Optional.of(BiosMaterialBlock.APPROVED_LOCKED);
        }
        return origin == BiosMaterialOrigin.CAPTURED
                ? Optional.of(BiosMaterialBlock.CAPTURED_NOT_DELETABLE) : Optional.empty();
    }
}
