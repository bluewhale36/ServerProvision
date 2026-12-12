package com.example.serverprovision.management.board.service.support;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.exception.BoardSupportConflictException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** S23-2-3 — 승인 · 해제의 검사 순서(404 → 403 → 409)와 전이 기록. */
class BoardSupportCommandServiceTest {

    private static final Set<Role> SUPER = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);
    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);

    private final BoardModelRepository repository = mock(BoardModelRepository.class);
    private final BoardSupportCommandService service = new BoardSupportCommandService(repository,
            new BoardSupportPolicy(List.of(board -> Optional.empty())),
            Clock.fixed(Instant.parse("2026-11-21T07:00:00Z"), ZoneId.of("Asia/Seoul")));

    private BoardModel stub(Vendor vendor) {
        BoardModel board = BoardModel.builder().id(5L).vendor(vendor).modelName("MS73-HB1").isEnabled(true).isDeleted(false).build();
        given(repository.findByIdAndIsDeletedFalse(5L)).willReturn(Optional.of(board));
        return board;
    }

    @Test
    @DisplayName("승인 · 해제: 시각(Clock) · 사람을 남기며 전이")
    void approveThenRevoke() {
        BoardModel board = stub(Vendor.GIGABYTE);
        service.approve(5L, SUPER, "super");
        assertThat(board.isSupported()).isTrue();
        assertThat(board.getSupport().getChangedAt()).hasHour(16);
        service.revoke(5L, SUPER, "super");
        assertThat(board.isSupported()).isFalse();
    }

    @Test
    @DisplayName("404 → 403 → 409 순서: 휴지통은 권한보다 먼저, 권한은 상태보다 먼저")
    void order() {
        given(repository.findByIdAndIsDeletedFalse(9L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.approve(9L, ADMIN, "admin")).isInstanceOf(BoardModelNotFoundException.class);

        BoardModel board = stub(Vendor.GIGABYTE);
        assertThatThrownBy(() -> service.approve(5L, ADMIN, "admin")).isInstanceOf(BoardAccessDeniedException.class)
                .hasMessage("지원 상태는 최고 관리자만 바꿀 수 있습니다.");
        board.approveSupport("super", java.time.LocalDateTime.now());
        assertThatThrownBy(() -> service.approve(5L, SUPER, "super")).isInstanceOf(BoardSupportConflictException.class)
                .hasMessage("이미 지원으로 승인된 보드입니다.");
        board.revokeSupport("super", java.time.LocalDateTime.now());
        assertThatThrownBy(() -> service.revoke(5L, SUPER, "super")).isInstanceOf(BoardSupportConflictException.class)
                .hasMessage("이미 미검증 상태입니다.");
    }
}
