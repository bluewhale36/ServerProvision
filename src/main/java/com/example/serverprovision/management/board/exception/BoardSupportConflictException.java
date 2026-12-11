package com.example.serverprovision.management.board.exception;

import com.example.serverprovision.global.exception.ConflictException;

/** 지원 승인 전제가 모자라거나 이미 그 상태인 보드의 승인 · 해제(S23-2-3). 정상 화면에서는 버튼이 막혀 있다. */
public class BoardSupportConflictException extends ConflictException {

    public BoardSupportConflictException(String message) {
        super(message);
    }
}
