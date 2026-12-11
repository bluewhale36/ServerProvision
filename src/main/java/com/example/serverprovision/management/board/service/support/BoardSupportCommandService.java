package com.example.serverprovision.management.board.service.support;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.BoardAction;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.exception.BoardSupportConflictException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Optional;

/** 지원 승인 · 해제(S23-2-3). 검사 순서는 보드(404), 권한(403), 상태와 전제(409)다. */
@Service
@RequiredArgsConstructor
public class BoardSupportCommandService {

    private final BoardModelRepository boardModelRepository;
    private final BoardSupportPolicy policy;
    private final Clock clock;

    @Transactional
    public void approve(Long boardModelId, Collection<Role> roles, String actor) {
        BoardModel board = permittedBoard(boardModelId, roles);
        throwIfBlocked(policy.approveBlock(board));
        board.approveSupport(actor, LocalDateTime.now(clock));
    }

    @Transactional
    public void revoke(Long boardModelId, Collection<Role> roles, String actor) {
        BoardModel board = permittedBoard(boardModelId, roles);
        throwIfBlocked(policy.revokeBlock(board));
        board.revokeSupport(actor, LocalDateTime.now(clock));
    }

    private BoardModel permittedBoard(Long boardModelId, Collection<Role> roles) {
        BoardModel board = boardModelRepository.findByIdAndIsDeletedFalse(boardModelId)
                .orElseThrow(() -> new BoardModelNotFoundException(boardModelId));
        if (policy.permissionBlock(roles).isPresent()) {
            throw new BoardAccessDeniedException(BoardAction.SUPPORT_CHANGE);
        }
        return board;
    }

    private static void throwIfBlocked(Optional<String> reason) {
        if (reason.isPresent()) {
            throw new BoardSupportConflictException(reason.get());
        }
    }
}
