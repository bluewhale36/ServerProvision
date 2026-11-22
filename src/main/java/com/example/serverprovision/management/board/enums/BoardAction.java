package com.example.serverprovision.management.board.enums;

import com.example.serverprovision.global.security.springsecurity.domain.Role;

import java.util.Collection;

/**
 * 보드 자원에서 권한이 필요한 동작과 그 최소 권한 · 거절 문구(S23-2-1 BIOS 자료, S23-2-3 지원 상태).
 */
public enum BoardAction {

    MATERIAL_MANAGE(Role.ADMIN, "BIOS 자료는 관리자만 올리거나 지울 수 있습니다."),
    SUPPORT_CHANGE(Role.SUPER_ADMIN, "지원 상태는 최고 관리자만 바꿀 수 있습니다.");

    private final Role minRole;
    private final String deniedMessage;

    BoardAction(Role minRole, String deniedMessage) {
        this.minRole = minRole;
        this.deniedMessage = deniedMessage;
    }

    /** 이 권한 집합으로 할 수 있는가. 권한은 펼쳐 저장하므로(상위 등급은 하위 행을 함께 가진다) 최소 권한 포함 여부만 본다. */
    public boolean allows(Collection<Role> roles) {
        return roles != null && roles.contains(minRole);
    }

    public String deniedMessage() {
        return deniedMessage;
    }
}
