package com.example.serverprovision.provisioning.setting.service.reference;

import com.example.serverprovision.management.board.entity.BoardModel;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 세팅 정의서에서 메인보드를 고를 수 있는지 판정한다.
 * 폼의 체크박스 비활성 표시와 저장 가드({@link ChosenBoardReader})가 같은 판정을 읽는다.
 */
@Component
public class BoardSelectionPolicy {

    public static final String DISABLED_REASON = "비활성 메인보드는 고를 수 없습니다.";

    /** 고를 수 있으면 비어 있고, 막히면 화면에 보일 사유 문장이다. 사용 중단 권고와 미검증은 막지 않는다. */
    public Optional<String> blockReason(BoardModel board) {
        return board.isEnabled() ? Optional.empty() : Optional.of(DISABLED_REASON);
    }
}
