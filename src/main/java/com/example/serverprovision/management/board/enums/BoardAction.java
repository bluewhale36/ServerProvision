package com.example.serverprovision.management.board.enums;

import com.example.serverprovision.global.security.springsecurity.authorization.RoleGatedAction;
import com.example.serverprovision.global.security.springsecurity.domain.Role;

/** 메인보드에서 등급이 필요한 동작과 그 최소 등급, 거절 문구. */
public enum BoardAction implements RoleGatedAction {

    /** 등록, 수정, 활성 전환, 휴지통 이동과 복구, 영구 삭제. */
    EDIT(Role.ADMIN, "메인보드는 관리자만 등록하거나 바꿀 수 있습니다."),
    /** 휴지통 화면의 복구, 보존 기간 연장, 영구 삭제, 유령 기록 정리. */
    TRASH_MANAGE(Role.ADMIN, "휴지통의 메인보드는 관리자만 처리할 수 있습니다."),
    SUPPORT_CHANGE(Role.SUPER_ADMIN, "지원 상태는 최고 관리자만 바꿀 수 있습니다.");

    private final Role minRole;
    private final String deniedMessage;

    BoardAction(Role minRole, String deniedMessage) {
        this.minRole = minRole;
        this.deniedMessage = deniedMessage;
    }

    @Override
    public Role minRole() {
        return minRole;
    }

    @Override
    public String deniedMessage() {
        return deniedMessage;
    }
}
