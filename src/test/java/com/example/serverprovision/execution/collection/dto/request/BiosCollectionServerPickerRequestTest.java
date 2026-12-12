package com.example.serverprovision.execution.collection.dto.request;

import com.example.serverprovision.execution.dto.request.ServerListQuery;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** 서버 고르기 창의 조회 조건. 게스트 서버 목록의 조건으로 바꾸는 규칙과 기간의 기본 범위를 본다. */
class BiosCollectionServerPickerRequestTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);

    @Test
    @DisplayName("목록 조건: 그 메인보드의 개시 전 서버로 좁히고 검색어와 기간을 그대로 싣는다. 회수된 서버는 넣지 않는다")
    void toListQuery() {
        ServerListQuery query = new BiosCollectionServerPickerRequest(" srv ", LocalDate.of(2026, 1, 1), TODAY, true)
                .toListQuery(5L);

        assertThat(query.q()).isEqualTo("srv");
        assertThat(query.boardModelIds()).containsExactly(5L);
        assertThat(query.statuses()).containsExactly(GuestServerStatus.REGISTERED);
        assertThat(query.includeDecommissioned()).isFalse();
        assertThat(query.from()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(query.to()).isEqualTo(TODAY);
        assertThat(query.phases()).isEmpty();
    }

    @Test
    @DisplayName("조건 없음: 검색어와 기간이 비어 있다. 조건을 걸기 전의 후보를 셀 때 쓴다")
    void none() {
        ServerListQuery query = BiosCollectionServerPickerRequest.none().toListQuery(5L);

        assertThat(query.q()).isNull();
        assertThat(query.from()).isNull();
        assertThat(query.to()).isNull();
        assertThat(BiosCollectionServerPickerRequest.none().isSelectableOnly()).isFalse();
    }

    @Test
    @DisplayName("비어 있는 기간 끝은 기본 범위(1 년 전부터 오늘)로 채우고, 적힌 끝은 그대로 둔다")
    void withDefaultRange() {
        BiosCollectionServerPickerRequest empty = BiosCollectionServerPickerRequest.none().withDefaultRange(TODAY);
        assertThat(empty.from()).isEqualTo(LocalDate.of(2025, 12, 8));
        assertThat(empty.to()).isEqualTo(TODAY);

        BiosCollectionServerPickerRequest given = new BiosCollectionServerPickerRequest(null, LocalDate.of(2024, 3, 1), null, null)
                .withDefaultRange(TODAY);
        assertThat(given.from()).isEqualTo(LocalDate.of(2024, 3, 1));
        assertThat(given.to()).isEqualTo(TODAY);
    }

    @Test
    @DisplayName("검색어는 앞뒤 공백을 떼고, 공백뿐이면 조건 없음이다")
    void trimsQuery() {
        assertThat(new BiosCollectionServerPickerRequest("   ", null, null, null).q()).isNull();
        assertThat(new BiosCollectionServerPickerRequest(" a ", null, null, null).q()).isEqualTo("a");
    }
}
