package com.example.serverprovision.management.board.service.support;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.spi.BoardSupportPrerequisite;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** S23-2-3 — 지원 승인 · 해제 판정 순서(이미 지원 → 비활성 → 제조사 → 전제)와 개시 보드 사유. */
class BoardSupportPolicyTest {

    private static final BoardSupportPrerequisite READY = board -> Optional.empty();
    private static final BoardSupportPrerequisite MISSING = board -> Optional.of("BIOS 레지스트리와 메뉴 자료가 있어야 지원으로 승인할 수 있습니다.");

    private static BoardModel board(Vendor vendor, boolean enabled) {
        return BoardModel.builder().id(1L).vendor(vendor).modelName("MS73-HB1")
                .isEnabled(enabled).isDeleted(false).build();
    }

    private static BoardSupportPolicy policy(BoardSupportPrerequisite... prerequisites) {
        return new BoardSupportPolicy(List.of(prerequisites));
    }

    @Test
    @DisplayName("승인: 미검증 · 활성 · GIGABYTE · 자료 있음이면 통과")
    void approve_passes() {
        assertThat(policy(READY).approveBlock(board(Vendor.GIGABYTE, true))).isEmpty();
    }

    @Test
    @DisplayName("승인 막힘 순서: 이미 지원 → 비활성 → 전제(앞 사유 하나만)")
    void approve_blockOrder() {
        BoardModel supported = board(Vendor.GIGABYTE, false);
        supported.approveSupport("super", LocalDateTime.now());
        assertThat(policy(MISSING).approveBlock(supported)).contains("이미 지원으로 승인된 보드입니다.");

        assertThat(policy(MISSING).approveBlock(board(Vendor.GIGABYTE, false))).contains("비활성 보드는 지원으로 바꿀 수 없습니다.");
        assertThat(policy(READY, MISSING).approveBlock(board(Vendor.GIGABYTE, true)))
                .contains("BIOS 레지스트리와 메뉴 자료가 있어야 지원으로 승인할 수 있습니다.");
    }

    @Test
    @DisplayName("해제: 지원이면 통과, 미검증이면 '이미 미검증 상태입니다.'")
    void revoke() {
        BoardModel board = board(Vendor.GIGABYTE, true);
        assertThat(policy().revokeBlock(board)).contains("이미 미검증 상태입니다.");
        board.approveSupport("super", LocalDateTime.now());
        assertThat(policy().revokeBlock(board)).isEmpty();
    }

    @Test
    @DisplayName("권한: 최고 관리자만. 버튼 사유는 권한이 상태보다 먼저")
    void permissionFirst() {
        BoardModel board = board(Vendor.GIGABYTE, false);
        assertThat(policy().permissionBlock(Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER))).isEmpty();
        assertThat(policy().actionBlock(board, Set.of(Role.ADMIN, Role.USER))).contains("지원 상태는 최고 관리자만 바꿀 수 있습니다.");
        assertThat(policy().actionBlock(board, Set.of(Role.SUPER_ADMIN))).contains("비활성 보드는 지원으로 바꿀 수 없습니다.");
    }

    @Test
    @DisplayName("전이는 바꾼 시각 · 사람을 남긴다")
    void transitions() {
        LocalDateTime at = LocalDateTime.of(2026, 11, 21, 16, 0);
        BoardModel board = board(Vendor.GIGABYTE, true);
        assertThat(board.isSupported()).isFalse();

        board.approveSupport("super", at);
        assertThat(board.isSupported()).isTrue();
        assertThat(board.getSupport().getChangedBy()).isEqualTo("super");
        assertThat(board.getSupport().getChangedAt()).isEqualTo(at);

        board.revokeSupport("other", at.plusHours(1));
        assertThat(board.isSupported()).isFalse();
        assertThat(board.getSupport().getChangedBy()).isEqualTo("other");
    }
}
