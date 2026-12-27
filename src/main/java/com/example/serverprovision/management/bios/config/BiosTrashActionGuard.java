package com.example.serverprovision.management.bios.config;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.global.trash.TrashActionGuard;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Optional;

/** 휴지통 화면의 BIOS 펌웨어 복구, 연장, 영구 삭제도 관리자 이상이다. 복구하면 굽기 목표가 바뀔 수 있다. */
@Component
public class BiosTrashActionGuard implements TrashActionGuard {

    @Override
    public ResourceType type() {
        return ResourceType.BIOS_BUNDLE;
    }

    @Override
    public Optional<String> blockReason(Collection<Role> roles) {
        return BiosAction.TRASH_MANAGE.blockReason(roles);
    }

    @Override
    public RuntimeException denied() {
        return new BiosAccessDeniedException(BiosAction.TRASH_MANAGE);
    }
}
