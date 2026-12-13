package com.example.serverprovision.provisioning.setting.service.reference;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.setting.exception.DisabledResourceReferenceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 저장 요청이 고른 메인보드를 읽는다. 펌웨어 업데이트 단계와 BIOS 설정 단계의 참조 검사기가 함께 쓴다.
 * 폼은 고를 수 없는 메인보드의 체크박스를 막으므로 여기서 거절되는 것은 직접 보낸 요청뿐이다.
 */
@Component
@RequiredArgsConstructor
class ChosenBoardReader {

    private final BoardModelRepository boardModelRepository;
    private final BoardSelectionPolicy boardSelectionPolicy;

    /** 없거나 휴지통에 있으면 404, {@link BoardSelectionPolicy} 가 막으면 409 로 거절한다. */
    BoardModel require(Long boardModelId) {
        BoardModel board = boardModelRepository.findByIdAndIsDeletedFalse(boardModelId)
                .orElseThrow(() -> new BoardModelNotFoundException(boardModelId));
        if (boardSelectionPolicy.blockReason(board).isPresent()) {
            throw new DisabledResourceReferenceException("boardModel", "메인보드 " + board.getModelName());
        }
        return board;
    }
}
