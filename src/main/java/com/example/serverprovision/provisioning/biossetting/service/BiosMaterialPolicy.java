package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.enums.BoardAction;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialBlock;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;

import java.util.Collection;
import java.util.Optional;

/**
 * BIOS 자료 업로드 · 삭제 판정(S23-2-1). 메인보드 목록 셋째 칸의 버튼 disabled 와 서버 가드가 같은 메서드를 부른다. 검사 순서는
 * 권한(403), 서비스의 버전 · 형식 검사(400), 채집본 충돌(409) 순이라 권한과 충돌을 따로 묻는다.
 */
public final class BiosMaterialPolicy {

    private BiosMaterialPolicy() {
    }

    public static Optional<BiosMaterialBlock> manageBlock(Collection<Role> roles) {
        return BoardAction.MATERIAL_MANAGE.allows(roles) ? Optional.empty() : Optional.of(BiosMaterialBlock.NOT_ADMIN);
    }

    /** 같은 (보드, 버전, 종류)에 이미 있는 행의 출처로 업로드를 막는가. 행이 없으면 {@code null} 을 넘긴다. */
    public static Optional<BiosMaterialBlock> uploadConflict(BiosMaterialOrigin existing) {
        return existing == null || existing.replaceableBy(BiosMaterialOrigin.UPLOADED)
                ? Optional.empty() : Optional.of(BiosMaterialBlock.CAPTURED_EXISTS);
    }

    public static Optional<BiosMaterialBlock> deleteConflict(BiosMaterialOrigin origin) {
        return origin == BiosMaterialOrigin.UPLOADED ? Optional.empty() : Optional.of(BiosMaterialBlock.CAPTURED_NOT_DELETABLE);
    }
}
