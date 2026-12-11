package com.example.serverprovision.management.board.exception;

import com.example.serverprovision.global.exception.DomainException;
import com.example.serverprovision.management.board.enums.BoardAction;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * 권한이 모자란 사용자의 보드 동작(direct POST · 권한이 바뀐 뒤의 stale 화면). 정상 화면에서는 버튼이 막혀 있다.
 * 시스템 설정과 같이 보안 계층이 아니라 도메인 403 으로 둔다(폼 제출에서도 닿기 때문, U7 CP5 F-1 선례).
 */
@ResponseStatus(HttpStatus.FORBIDDEN)
public class BoardAccessDeniedException extends DomainException {

    public BoardAccessDeniedException(BoardAction action) {
        super(action.deniedMessage());
    }
}
