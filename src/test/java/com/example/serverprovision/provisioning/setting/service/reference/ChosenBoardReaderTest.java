package com.example.serverprovision.provisioning.setting.service.reference;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.setting.exception.DisabledResourceReferenceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

class ChosenBoardReaderTest {

    private final BoardModelRepository boardModelRepository = Mockito.mock(BoardModelRepository.class);
    private final BoardSelectionPolicy policy = new BoardSelectionPolicy();
    private final ChosenBoardReader reader = new ChosenBoardReader(boardModelRepository, policy);

    private static BoardModel board(boolean enabled) {
        BoardModel board = Mockito.mock(BoardModel.class);
        given(board.isEnabled()).willReturn(enabled);
        Mockito.lenient().when(board.getModelName()).thenReturn("MS74-HB0");
        return board;
    }

    @Test
    @DisplayName("정책은 활성 메인보드를 막지 않고 비활성 메인보드는 사유와 함께 막는다")
    void policy_blocksDisabledOnly() {
        assertThat(policy.blockReason(board(true))).isEmpty();
        assertThat(policy.blockReason(board(false))).contains(BoardSelectionPolicy.DISABLED_REASON);
    }

    @Test
    @DisplayName("활성 메인보드는 그대로 돌려준다")
    void enabledBoard_isReturned() {
        BoardModel board = board(true);
        given(boardModelRepository.findByIdAndIsDeletedFalse(9L)).willReturn(Optional.of(board));

        assertThat(reader.require(9L)).isSameAs(board);
    }

    @Test
    @DisplayName("없거나 휴지통에 있는 메인보드는 404 로 거절한다")
    void missingBoard_isNotFound() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> reader.require(99L)).isInstanceOf(BoardModelNotFoundException.class);
    }

    @Test
    @DisplayName("비활성 메인보드는 409 로 거절하고 필드와 이름을 싣는다")
    void disabledBoard_isConflict() {
        BoardModel board = board(false);
        given(boardModelRepository.findByIdAndIsDeletedFalse(10L)).willReturn(Optional.of(board));

        assertThatThrownBy(() -> reader.require(10L))
                .isInstanceOf(DisabledResourceReferenceException.class)
                .hasMessageContaining("메인보드 MS74-HB0");
    }
}
