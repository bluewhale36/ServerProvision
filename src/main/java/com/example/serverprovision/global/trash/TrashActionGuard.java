package com.example.serverprovision.global.trash;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.security.springsecurity.domain.Role;

import java.util.Collection;
import java.util.Optional;

/**
 * 휴지통 화면에서 한 자원 종류의 복구, 보존기간 연장, 영구 삭제에 필요한 등급. 휴지통은 자원 종류를 모르므로
 * 등급이 필요한 도메인이 구현해 끼운다. 구현이 없는 종류는 누구나 할 수 있다.
 */
public interface TrashActionGuard {

    ResourceType type();

    /** 등급이 모자라면 그 사유. 화면의 비활성 사유로 쓴다. */
    Optional<String> blockReason(Collection<Role> roles);

    /** 등급이 모자란 요청에 던질 예외. 403 으로 매핑되는 도메인 예외를 준다. */
    RuntimeException denied();
}
