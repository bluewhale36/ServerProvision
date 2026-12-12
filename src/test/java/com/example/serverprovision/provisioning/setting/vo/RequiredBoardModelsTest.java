package com.example.serverprovision.provisioning.setting.vo;

import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.FirmwareSelectionRequest;
import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link RequiredBoardModels} 단위 — 요구 보드 추출과 대조 판정 (U3-5-a).
 *
 * <p>추출은 {@code AbstractProcessRequest.requiredBoardModel()} 다형 accessor 를 타므로 단계 타입을
 * {@code instanceof} 로 가르지 않는다. 그래서 여기 검증은 "어떤 단계 조합에서 무엇이 나오는가" 에 집중한다.</p>
 */
class RequiredBoardModelsTest {

    private static final Function<Long, String> NAMES = id -> "MS03-CE0";

    private static BoardModelSelectionRequest auto() {
        return new BoardModelSelectionRequest(BoardModelSelectionMode.AUTO, null);
    }

    private static BoardModelSelectionRequest specified(Long boardId) {
        return BoardModelSelectionRequest.specified(boardId);
    }

    private static BasicUpdateRequest firmware(BoardModelSelectionRequest board) {
        FirmwareSelectionRequest latest = new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null);
        return new BasicUpdateRequest(board, latest, latest);
    }

    /**
     * 보드를 고르지 않는 단계 — 베이스의 기본 구현({@code null})을 그대로 쓴다.
     *
     * <p>실재 타입(OS 설치 등) 대신 최소 구현을 쓰는 이유는, 여기서 확인하려는 것이 <b>다형 accessor 의
     * 기본값</b>이지 특정 단계 타입의 필드가 아니기 때문이다. 보드를 고르지 않는 단계가 늘어도 이 검증은
     * 그대로 성립한다.</p>
     */
    private static AbstractProcessRequest boardUnaware() {
        return new AbstractProcessRequest() {
            @Override
            public SettingProcessType processType() {
                return SettingProcessType.OS_INSTALLATION;
            }
        };
    }

    // ─────────────────────────── 추출 ───────────────────────────

    @Test
    @DisplayName("추출 — 보드를 고르는 단계가 없으면 요구 보드도 없다")
    void from_noBoardAwareProcess_returnsNull() {
        List<AbstractProcessRequest> processes = List.of(boardUnaware());

        assertThat(RequiredBoardModels.from(processes, NAMES)).isNull();
    }

    @Test
    @DisplayName("추출 — 전부 AUTO 면 요구하는 보드가 없다(실행 시점 감지)")
    void from_allAuto_returnsNull() {
        List<AbstractProcessRequest> processes = List.of(firmware(auto()), new BasicSettingRequest(List.of(7L)));

        assertThat(RequiredBoardModels.from(processes, NAMES)).isNull();
    }

    @Test
    @DisplayName("추출 — SPECIFIED 면 그 보드를 요구한다")
    void from_specified_returnsBoard() {
        List<AbstractProcessRequest> processes = List.of(firmware(specified(3L)));

        RequiredBoardModels required = RequiredBoardModels.from(processes, NAMES);

        assertThat(required).isNotNull();
        assertThat(required.ids()).containsExactly(3L);
        assertThat(required.boards().getFirst().name()).isEqualTo("MS03-CE0");
    }

    @Test
    @DisplayName("추출 — 펌웨어와 BIOS 설정이 같은 보드를 지정하면 하나로 모인다")
    void from_bothProcessesSpecifySameBoard_returnsOne() {
        List<AbstractProcessRequest> processes = List.of(
                firmware(specified(3L)),
                new BasicSettingRequest(specified(3L), List.of(7L)));

        assertThat(RequiredBoardModels.from(processes, NAMES).ids()).containsExactly(3L);
    }

    @Test
    @DisplayName("추출 — 목록이 null 이면 요구 보드도 없다(방어)")
    void from_nullProcesses_returnsNull() {
        assertThat(RequiredBoardModels.from(null, NAMES)).isNull();
    }

    // ─────────────────────────── 대조 ───────────────────────────

    @Test
    @DisplayName("대조 — 서버 보드가 같으면 통과")
    void blockReasonFor_sameBoard_passes() {
        RequiredBoardModels required = new RequiredBoardModels(List.of(new RequiredBoardModels.Board(3L, "MS03-CE0")));

        assertThat(required.blockReasonFor(3L, "MS03-CE0")).isNull();
    }

    @Test
    @DisplayName("대조 — 서버 보드가 다르면 요구 보드와 실제 보드를 함께 알린다")
    void blockReasonFor_differentBoard_explainsBoth() {
        RequiredBoardModels required = new RequiredBoardModels(List.of(new RequiredBoardModels.Board(3L, "MS03-CE0")));

        String reason = required.blockReasonFor(9L, "X11SPM");

        assertThat(reason).contains("MS03-CE0").contains("X11SPM");
    }

    @Test
    @DisplayName("대조 — 서버 보드를 아직 모르면 막지 않는다(수집 전 서버에 미리 할당하는 흐름 보호)")
    void blockReasonFor_unknownServerBoard_passes() {
        RequiredBoardModels required = new RequiredBoardModels(List.of(new RequiredBoardModels.Board(3L, "MS03-CE0")));

        assertThat(required.blockReasonFor(null, null)).isNull();
    }

    @Test
    @DisplayName("U10 — 보드를 여럿 지정하면 집합으로 뽑고, 집합에 없는 서버 보드만 막으며 사유에 지정 보드를 모두 적는다")
    void multipleBoards() {
        List<AbstractProcessRequest> processes = List.of(firmware(BoardModelSelectionRequest.specified(3L, 7L)));

        RequiredBoardModels required = RequiredBoardModels.from(processes, id -> id == 3L ? "MS03-CE0" : "MS74-HB0");

        assertThat(required.ids()).containsExactly(3L, 7L);
        assertThat(required.blockReasonFor(7L, "MS74-HB0")).isNull();
        assertThat(required.blockReasonFor(9L, "MS04-CE0"))
                .isEqualTo("본 게스트 서버의 메인보드(MS04-CE0)가 정의서가 지정한 메인보드(MS03-CE0, MS74-HB0)에 없습니다.");
    }

    @Test
    @DisplayName("U10 — 고르기 창 보드 열 라벨은 셋까지 이름을 적고 넘으면 '외 n' 으로 줄인다")
    void label() {
        RequiredBoardModels four = new RequiredBoardModels(List.of(new RequiredBoardModels.Board(1L, "MS03-CE0"),
                new RequiredBoardModels.Board(2L, "MS04-CE0"), new RequiredBoardModels.Board(3L, "MS73-HB1"),
                new RequiredBoardModels.Board(4L, "MS74-HB0")));

        assertThat(four.label()).isEqualTo("MS03-CE0, MS04-CE0, MS73-HB1 외 1");
        assertThat(new RequiredBoardModels(List.of(new RequiredBoardModels.Board(1L, "MS03-CE0"))).label()).isEqualTo("MS03-CE0");
    }
}
