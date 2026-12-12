package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 메인보드 선택을 여럿으로 넓힌 계약(U10)과 옛 저장 JSON 읽기를 고정한다. 할당 스냅샷이 옛 JSON 을 그대로 얼려 두기 때문이다. */
class BoardModelSelectionRequestTest {

    private final ObjectMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("옛 JSON 의 boardModelId 하나는 boardModelIds 한 개로, AUTO 는 빈 목록으로 읽는다")
    void readsLegacyJson() {
        BoardModelSelectionRequest legacy = mapper.readValue("{\"mode\":\"SPECIFIED\",\"boardModelId\":6}", BoardModelSelectionRequest.class);
        BoardModelSelectionRequest auto = mapper.readValue("{\"mode\":\"AUTO\"}", BoardModelSelectionRequest.class);

        assertThat(legacy.boardModelIds()).containsExactly(6L);
        assertThat(legacy.isSingleBoard()).isTrue();
        assertThat(auto.isAuto()).isTrue();
        assertThat(auto.boardModelIds()).isEmpty();
        assertThat(auto.accepts(99L)).isTrue();
    }

    @Test
    @DisplayName("쓸 때는 mode 와 boardModelIds 만 쓴다. 판정 메서드는 JSON 에 나가지 않는다")
    void writesOnlyContractFields() {
        String json = mapper.writeValueAsString(BoardModelSelectionRequest.specified(1L, 2L));

        assertThat(json).isEqualTo("{\"mode\":\"SPECIFIED\",\"boardModelIds\":[1,2]}");
        assertThat(mapper.readValue(json, BoardModelSelectionRequest.class).boardModelIds()).containsExactly(1L, 2L);
    }

    @Test
    @DisplayName("정합: 지정은 보드 1 개 이상 · 중복 없음, 새로 저장할 때는 자동 감지를 받지 않는다(Q2)")
    void consistency() {
        assertThat(BoardModelSelectionRequest.specified(1L, 2L).isModeConsistent()).isTrue();
        assertThat(BoardModelSelectionRequest.specified(1L, 1L).isModeConsistent()).isFalse();
        assertThat(new BoardModelSelectionRequest(BoardModelSelectionMode.SPECIFIED, List.of()).isModeConsistent()).isFalse();
        assertThat(new BoardModelSelectionRequest(BoardModelSelectionMode.AUTO, List.of(1L)).isModeConsistent()).isFalse();
        assertThat(new BoardModelSelectionRequest(BoardModelSelectionMode.AUTO, null).isBoardChosen()).isFalse();
        assertThat(BoardModelSelectionRequest.specified(1L).isBoardChosen()).isTrue();
    }

    @Test
    @DisplayName("보드 하나일 때만 버전 지정 가능, 받아 주는 보드와 같은 집합 비교")
    void singleBoardAndSameAs() {
        assertThat(BoardModelSelectionRequest.specified(1L).isSingleBoard()).isTrue();
        assertThat(BoardModelSelectionRequest.specified(1L, 2L).isSingleBoard()).isFalse();
        assertThat(BoardModelSelectionRequest.specified(1L, 2L).accepts(2L)).isTrue();
        assertThat(BoardModelSelectionRequest.specified(1L, 2L).accepts(3L)).isFalse();
        assertThat(BoardModelSelectionRequest.specified(1L, 2L).sameAs(BoardModelSelectionRequest.specified(2L, 1L))).isTrue();
        assertThat(BoardModelSelectionRequest.specified(1L).sameAs(BoardModelSelectionRequest.specified(1L, 2L))).isFalse();
    }
}
