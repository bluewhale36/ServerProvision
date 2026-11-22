package com.example.serverprovision.management.board.service.support;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.BoardAction;
import com.example.serverprovision.management.board.enums.BoardSupportBlock;
import com.example.serverprovision.management.board.spi.BoardSupportPrerequisite;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 지원 승인 · 해제의 판정 순서(S23-2-3). 셋째 칸 버튼의 비활성 사유와 서버의 403 · 409 가 이 메서드들을 함께 부른다.
 * 승인 순서는 이미 지원, 비활성, 승인 전제(SPI) 다. 휴지통 보드는 조회에서 404 로 먼저 끝난다.
 */
@Component
@RequiredArgsConstructor
public class BoardSupportPolicy {

    private final List<BoardSupportPrerequisite> prerequisites;

    /** 최고 관리자가 아니면 그 사유. */
    public Optional<String> permissionBlock(Collection<Role> roles) {
        return BoardAction.SUPPORT_CHANGE.allows(roles) ? Optional.empty()
                : Optional.of(BoardAction.SUPPORT_CHANGE.deniedMessage());
    }

    public Optional<String> approveBlock(BoardModel board) {
        if (board.isSupported()) {
            return Optional.of(BoardSupportBlock.ALREADY_SUPPORTED.message());
        }
        if (!board.isEnabled()) {
            return Optional.of(BoardSupportBlock.DISABLED.message());
        }
        return prerequisites.stream()
                .map(prerequisite -> prerequisite.blockReason(board).orElse(null))
                .filter(Objects::nonNull)
                .findFirst();
    }

    public Optional<String> revokeBlock(BoardModel board) {
        return board.isSupported() ? Optional.empty() : Optional.of(BoardSupportBlock.ALREADY_UNVERIFIED.message());
    }

    /** 지금 상태에서 할 수 있는 동작(승인 또는 해제)을 막는 사유. 권한이 먼저다. 셋째 칸 버튼이 이것을 본다. */
    public Optional<String> actionBlock(BoardModel board, Collection<Role> roles) {
        return permissionBlock(roles).or(() -> board.isSupported() ? revokeBlock(board) : approveBlock(board));
    }
}
