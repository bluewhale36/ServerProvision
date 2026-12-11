package com.example.serverprovision.execution.collection.dto.request;

import com.example.serverprovision.execution.dto.request.ServerListQuery;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.global.web.list.vo.DateRange;
import com.example.serverprovision.global.web.list.vo.DateRangeQuery;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.Set;

/**
 * 펌웨어 칸의 서버 고르기 창의 조회 조건. 검색어와 등록 시각은 게스트 서버 목록의 조건으로 넘겨 같은 술어가 거른다.
 * 이 record 가 직접 다루는 것은 수집 가능 여부 하나다. 서버마다 시작 가드에 물어야 알 수 있어 받은 줄에서 거른다.
 *
 * @param q              검색어. 비면 전체
 * @param from           등록 시각 시작일. 비면 기본 범위의 시작
 * @param to             등록 시각 종료일. 비면 오늘
 * @param selectableOnly 수집할 수 있는 서버만 보일지
 */
public record BiosCollectionServerPickerRequest(
        String q,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        Boolean selectableOnly
) implements DateRangeQuery {

    public BiosCollectionServerPickerRequest {
        q = (q == null || q.isBlank()) ? null : q.trim();
    }

    /** 조건 없음. */
    public static BiosCollectionServerPickerRequest none() {
        return new BiosCollectionServerPickerRequest(null, null, null, null);
    }

    /** 비어 있는 기간 끝을 기본 범위로 채운 조건. 조회와 조건 창의 날짜 칸이 이 값을 쓴다. */
    public BiosCollectionServerPickerRequest withDefaultRange(LocalDate today) {
        DateRange filled = range().withDefault(today);
        return new BiosCollectionServerPickerRequest(q, filled.from(), filled.to(), selectableOnly);
    }

    /** 그 메인보드의 개시 전 서버를 이 조건의 검색어와 기간으로 찾는 목록 조건. */
    public ServerListQuery toListQuery(Long boardId) {
        return new ServerListQuery(null, q, null, Set.of(GuestServerStatus.REGISTERED), false, Set.of(boardId),
                from, to, null, null);
    }

    public boolean isSelectableOnly() {
        return Boolean.TRUE.equals(selectableOnly);
    }
}
