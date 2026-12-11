package com.example.serverprovision.management.board.service.support;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.dto.response.BoardSupportResponse;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.management.board.vo.BoardSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

/** 셋째 칸 '지원 상태' 행(S23-2-3). 버튼 사유는 승인 · 해제 서버 가드와 같은 {@link BoardSupportPolicy} 다. 휴지통 보드는 빠진다. */
@Service
@RequiredArgsConstructor
public class BoardSupportQueryService {

    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final BoardModelRepository boardModelRepository;
    private final BoardSupportPolicy policy;

    @Transactional(readOnly = true)
    public Map<Long, BoardSupportResponse> forBoards(Collection<Long> boardModelIds, Collection<Role> roles) {
        return boardModelRepository.findAllById(boardModelIds).stream()
                .filter(board -> !board.isDeleted())
                .collect(Collectors.toMap(BoardModel::getId, board -> responseOf(board, roles)));
    }

    private BoardSupportResponse responseOf(BoardModel board, Collection<Role> roles) {
        BoardSupport support = board.getSupport();
        return new BoardSupportResponse(support.getStatus().label(), board.isSupported(),
                support.getChangedAt() == null ? null : AT.format(support.getChangedAt()), support.getChangedBy(),
                policy.actionBlock(board, roles).orElse(null));
    }
}
