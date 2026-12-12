package com.example.serverprovision.provisioning.setting.vo;

import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 세팅 정의서가 요구하는 메인보드 집합(U3-5-a, U10). 하드웨어 대조의 첫 번째 축이다.
 *
 * <p>펌웨어 업데이트와 BIOS 설정 단계가 보드를 지정한다. 펌웨어는 보드별 바이너리이고 BIOS 세팅 템플릿은 보드에 매여 있어,
 * 지정한 정의서는 그 보드들의 서버에만 붙일 수 있다. 두 단계의 선택은 같은 집합이어야 한다({@code SettingSaveRequest}).</p>
 */
public record RequiredBoardModels(List<Board> boards) {

    /** 화면 라벨에 이름을 다 적는 보드 수. 넘으면 '외 n' 으로 줄인다(U10 Q6). */
    private static final int LABEL_NAME_LIMIT = 3;

    public RequiredBoardModels {
        boards = List.copyOf(boards);
    }

    /** 요구 보드 하나. 대조는 id 로 하고 이름은 안내 문장에만 쓴다. */
    public record Board(Long id, String name) {
        public Board {
            Objects.requireNonNull(id, "요구 보드 모델 id 는 null 일 수 없습니다.");
        }
    }

    /**
     * 단계 목록에서 요구 보드를 뽑는다. 지정한 단계가 없거나 옛 자동 감지뿐이면 {@code null}('보드 무관')이다.
     * 각 단계가 {@link AbstractProcessRequest#requiredBoardModel()} 로 다형 응답하고, 두 단계의 집합이 같다는 것은 저장 검증이
     * 강제하므로 처음 발견한 지정을 쓴다.
     *
     * @param boardName 보드 모델명 조회. 이 값 객체가 리포지토리를 알지 않도록 호출자가 공급한다
     */
    public static RequiredBoardModels from(List<? extends AbstractProcessRequest> processes,
                                           Function<Long, String> boardName) {
        if (processes == null) {
            return null;
        }
        return processes.stream()
                .map(AbstractProcessRequest::requiredBoardModel)
                .filter(selection -> selection != null && !selection.isAuto())
                .map(BoardModelSelectionRequest::boardModelIds)
                .filter(ids -> !ids.isEmpty())
                .findFirst()
                .map(ids -> new RequiredBoardModels(ids.stream().map(id -> new Board(id, boardName.apply(id))).toList()))
                .orElse(null);
    }

    public List<Long> ids() {
        return boards.stream().map(Board::id).toList();
    }

    public boolean contains(Long boardModelId) {
        return ids().contains(boardModelId);
    }

    /** 고르기 창 보드 열의 글자. */
    public String label() {
        String shown = boards.stream().limit(LABEL_NAME_LIMIT).map(Board::name).collect(Collectors.joining(", "));
        int rest = boards.size() - LABEL_NAME_LIMIT;
        return rest > 0 ? shown + " 외 " + rest : shown;
    }

    /**
     * 이 서버에 붙일 수 있으면 {@code null}, 아니면 화면 안내이자 서버 거절 사유다.
     *
     * <p>서버 보드를 아직 모르면 막지 않는다. 수집 전 서버에 미리 할당해 두고 부팅시키는 흐름이 실재하기 때문이다.</p>
     */
    public String blockReasonFor(Long serverBoardModelId, String serverBoardModelName) {
        if (serverBoardModelId == null || contains(serverBoardModelId)) {
            return null;
        }
        String names = boards.stream().map(Board::name).collect(Collectors.joining(", "));
        return "본 게스트 서버의 메인보드(" + (serverBoardModelName != null ? serverBoardModelName : "다른 보드")
                + ")가 정의서가 지정한 메인보드(" + names + ")에 없습니다.";
    }
}
