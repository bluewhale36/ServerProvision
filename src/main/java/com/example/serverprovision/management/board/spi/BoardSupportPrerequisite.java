package com.example.serverprovision.management.board.spi;

import com.example.serverprovision.management.board.entity.BoardModel;

import java.util.Optional;

/**
 * 메인보드를 '지원' 으로 승인하기 전에 갖춰야 할 것 하나(S23-2-3). 보드 도메인 밖(BIOS 자료 등)이 구현해 끼운다.
 * 보드 쪽이 그 도메인을 직접 부르면 의존이 거꾸로 하나 더 생기므로 확장점으로 받는다.
 */
public interface BoardSupportPrerequisite {

    /** 갖춰지지 않았으면 화면 사유이자 409 문구, 갖춰졌으면 빈 값. */
    Optional<String> blockReason(BoardModel board);
}
