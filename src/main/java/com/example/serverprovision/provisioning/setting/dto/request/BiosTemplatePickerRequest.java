package com.example.serverprovision.provisioning.setting.dto.request;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 정의서 폼의 BIOS 세팅 템플릿 조회 창 조건(U12). 저장하지 않은 폼의 지금 값을 실어 서버가 줄마다 고를 수 있는지 판정한다.
 *
 * @param boardIds         펌웨어 업데이트 단계에서 고른 메인보드. 이 보드의 템플릿만 후보다
 * @param pinnedFirmwareId 보드 하나에 지정한 BIOS 펌웨어. '최신 버전' 이면 없다
 * @param q                템플릿 이름의 일부. 비면 전체
 * @param boards           조건 창의 메인보드 칩. 비면 고른 보드 전부
 */
public record BiosTemplatePickerRequest(List<Long> boardIds, Long pinnedFirmwareId, String q, Set<Long> boards) {

    public BiosTemplatePickerRequest {
        boardIds = boardIds == null ? List.of() : boardIds.stream().filter(id -> id != null).distinct().toList();
        q = (q == null || q.isBlank()) ? null : q.trim();
        boards = boards == null ? Set.of() : Set.copyOf(boards.stream().filter(id -> id != null).toList());
    }

    /** 지정은 보드가 하나일 때만 뜻이 있다(BasicUpdateRequest.pinnedBiosFirmwareId 와 같은 조건). */
    public Optional<Long> pinned() {
        return boardIds.size() == 1 ? Optional.ofNullable(pinnedFirmwareId) : Optional.empty();
    }

    /** 칩과 검색어로 좁힌 뒤에도 그 보드의 템플릿을 보이는가. */
    public boolean shows(Long boardId) {
        return boardIds.contains(boardId) && (boards.isEmpty() || boards.contains(boardId));
    }

    public boolean matchesName(String name) {
        return q == null || name.toLowerCase().contains(q.toLowerCase());
    }
}
