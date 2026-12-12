package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * 메인보드 모델 선택. {@code {"mode":"SPECIFIED","boardModelIds":[1,2]}} 꼴이다(U10 에서 보드 하나를 목록으로 넓혔다).
 *
 * <p>U10 전에 저장된 {@code {"mode":"SPECIFIED","boardModelId":1}} 과 {@code {"mode":"AUTO"}} 도 읽는다. 할당 스냅샷이
 * payload 를 그대로 얼려 두므로 옛 모양을 읽지 못하면 이미 할당된 서버가 깨진다. 저장할 때는 지정만 받는다(Q2).</p>
 */
public record BoardModelSelectionRequest(

        @NotNull(message = "보드 모델 선택 방식은 필수 값입니다.")
        BoardModelSelectionMode mode,

        List<Long> boardModelIds
) {

    public static final String NO_BOARD_CHOSEN = "메인보드를 하나 이상 골라야 합니다.";

    public BoardModelSelectionRequest {
        boardModelIds = boardModelIds != null ? List.copyOf(boardModelIds) : List.of();
    }

    @JsonCreator
    public static BoardModelSelectionRequest of(
            @JsonProperty("mode")          BoardModelSelectionMode mode,
            @JsonProperty("boardModelIds") List<Long> boardModelIds,
            @JsonProperty("boardModelId")  Long legacyBoardModelId
    ) {
        if ((boardModelIds == null || boardModelIds.isEmpty()) && legacyBoardModelId != null) {
            return new BoardModelSelectionRequest(mode, List.of(legacyBoardModelId));
        }
        return new BoardModelSelectionRequest(mode, boardModelIds);
    }

    /** 보드를 지정한 선택. 프로그램 조립과 시험이 쓴다. */
    public static BoardModelSelectionRequest specified(Long... boardModelIds) {
        return new BoardModelSelectionRequest(BoardModelSelectionMode.SPECIFIED, List.of(boardModelIds));
    }

    /** 방식과 보드의 정합. 지정은 보드 1 개 이상 · 중복 없음, 자동 감지는 보드 없음. */
    @JsonIgnore
    @AssertTrue(message = "메인보드를 하나 이상 골라야 하며 같은 메인보드를 두 번 고를 수 없습니다.")
    public boolean isModeConsistent() {
        if (mode == null) return true;  // mode 자체의 @NotNull 위반이 이미 보고된다
        if (boardModelIds.stream().anyMatch(Objects::isNull)
                || boardModelIds.size() != new HashSet<>(boardModelIds).size()) {
            return false;
        }
        return (mode == BoardModelSelectionMode.SPECIFIED) == !boardModelIds.isEmpty();
    }

    /** 새로 저장하는 정의서는 보드를 지정해야 한다(Q2). 자동 감지는 U10 전 데이터를 읽을 때만 남는다. */
    @JsonIgnore
    @AssertTrue(message = NO_BOARD_CHOSEN)
    public boolean isBoardChosen() {
        return mode != BoardModelSelectionMode.AUTO;
    }

    @JsonIgnore
    public boolean isAuto() {
        return mode == BoardModelSelectionMode.AUTO;
    }

    /** 보드가 하나로 정해졌는가. 그때만 BIOS · BMC 버전을 지정할 수 있다(Q4). */
    @JsonIgnore
    public boolean isSingleBoard() {
        return !isAuto() && boardModelIds.size() == 1;
    }

    /** 이 선택이 그 보드를 받아 주는가. 자동 감지는 모든 보드를 받는다. */
    public boolean accepts(Long boardModelId) {
        return isAuto() || boardModelIds.contains(boardModelId);
    }

    /** 같은 선택인가. 순서는 보지 않는다. */
    public boolean sameAs(BoardModelSelectionRequest other) {
        return other != null && isAuto() == other.isAuto()
                && new HashSet<>(boardModelIds).equals(new HashSet<>(other.boardModelIds));
    }
}
