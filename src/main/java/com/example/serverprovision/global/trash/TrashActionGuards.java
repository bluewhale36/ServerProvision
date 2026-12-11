package com.example.serverprovision.global.trash;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 휴지통 화면의 등급 판정 한 곳. 행의 비활성 사유와 요청의 서버 가드가 같은 {@link TrashActionGuard} 를 본다.
 * 가드를 끼우지 않은 자원 종류는 막지 않는다.
 */
@Component
public class TrashActionGuards {

    private final Map<ResourceType, TrashActionGuard> byType;

    public TrashActionGuards(List<TrashActionGuard> guards) {
        this.byType = guards.stream().collect(Collectors.toMap(TrashActionGuard::type, Function.identity()));
    }

    /** 이 등급으로 그 종류의 행을 다룰 수 없으면 그 사유. */
    public Optional<String> blockReason(ResourceType type, Collection<Role> roles) {
        return Optional.ofNullable(byType.get(type)).flatMap(guard -> guard.blockReason(roles));
    }

    /** 등급이 모자란 요청이면 그 도메인의 403 예외를 던진다. 화면이 먼저 막으므로 주소를 직접 넣은 요청에서만 닿는다. */
    public void assertAllowed(ResourceType type, Collection<Role> roles) {
        TrashActionGuard guard = byType.get(type);
        if (guard != null && guard.blockReason(roles).isPresent()) {
            throw guard.denied();
        }
    }
}
