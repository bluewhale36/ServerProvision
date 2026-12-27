package com.example.serverprovision.management.bios.enums;

import com.example.serverprovision.global.security.springsecurity.authorization.RoleGatedAction;
import com.example.serverprovision.global.security.springsecurity.domain.Role;

/** BIOS 펌웨어에서 등급이 필요한 동작과 그 최소 등급, 거절 문구. BMC 펌웨어는 이 판정을 쓰지 않는다. */
public enum BiosAction implements RoleGatedAction {

    /** 등록, 수정, 순위 변경, 활성 전환, 휴지통 이동과 복구, 영구 삭제. 모두 굽기 목표를 바꿀 수 있는 동작이다. */
    EDIT(Role.ADMIN, "BIOS 펌웨어는 관리자만 등록하거나 바꿀 수 있습니다."),
    /** 휴지통 화면의 복구, 보존 기간 연장, 영구 삭제, 유령 기록 정리. */
    TRASH_MANAGE(Role.ADMIN, "휴지통의 BIOS 펌웨어는 관리자만 처리할 수 있습니다."),
    MATERIAL_MANAGE(Role.ADMIN, "BIOS 자료는 관리자만 올리거나 지울 수 있습니다."),
    APPROVAL_CHANGE(Role.SUPER_ADMIN, "승인은 최고 관리자만 할 수 있습니다."),
    COLLECT(Role.ADMIN, "BIOS 자료 수집은 관리자만 할 수 있습니다.");

    private final Role minRole;
    private final String deniedMessage;

    BiosAction(Role minRole, String deniedMessage) {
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
