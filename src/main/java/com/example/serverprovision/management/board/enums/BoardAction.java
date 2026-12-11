package com.example.serverprovision.management.board.enums;

import com.example.serverprovision.global.security.springsecurity.domain.Role;

import java.util.Collection;
import java.util.Optional;

/** 메인보드에서 등급이 필요한 동작과 그 최소 등급, 거절 문구. */
public enum BoardAction {

    /** 등록, 수정, 활성 전환, 휴지통 이동과 복구, 영구 삭제. */
    EDIT(Role.ADMIN, "메인보드는 관리자만 등록하거나 바꿀 수 있습니다."),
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

    /** 등급이 모자라면 그 사유. 화면의 비활성 사유와 서버의 403 이 이 문장을 함께 쓴다. */
    public Optional<String> blockReason(Collection<Role> roles) {
        return allows(roles) ? Optional.empty() : Optional.of(deniedMessage);
    }
}
