package com.example.serverprovision.management.board.config;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.global.trash.TrashActionGuard;
import com.example.serverprovision.management.board.enums.BoardAction;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Optional;

/** 휴지통 화면의 메인보드 복구, 연장, 영구 삭제도 관리자 이상이다. */
@Component
public class BoardTrashActionGuard implements TrashActionGuard {

    @Override
    public ResourceType type() {
        return ResourceType.BOARD_MODEL;
    }

    @Override
    public Optional<String> blockReason(Collection<Role> roles) {
        return BoardAction.TRASH_MANAGE.blockReason(roles);
    }

    @Override
    public RuntimeException denied() {
        return new BoardAccessDeniedException(BoardAction.TRASH_MANAGE);
    }
}
