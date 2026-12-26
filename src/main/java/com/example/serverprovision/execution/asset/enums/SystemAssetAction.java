package com.example.serverprovision.execution.asset.enums;

import com.example.serverprovision.global.security.springsecurity.authorization.RoleGatedAction;
import com.example.serverprovision.global.security.springsecurity.domain.Role;

/** 시스템 자산에서 등급이 필요한 동작과 그 최소 등급, 거절 문구. */
public enum SystemAssetAction implements RoleGatedAction {

    /** 구획 봉인. 지금 디스크에 있는 파일을 새 기준으로 굳히는 일이라 내용 변경 수용처럼 최고 관리자만 한다. */
    SEAL(Role.SUPER_ADMIN, "무결성 봉인은 최고 관리자만 할 수 있습니다."),

    /** 진단 자산의 교체와 되돌리기. 파일을 바꾼 뒤 스스로 다시 봉인하므로 봉인과 같은 등급이다. */
    REPLACE(Role.SUPER_ADMIN, "진단 자산의 교체와 되돌리기는 최고 관리자만 할 수 있습니다.");

    private final Role minRole;
    private final String deniedMessage;

    SystemAssetAction(Role minRole, String deniedMessage) {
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
