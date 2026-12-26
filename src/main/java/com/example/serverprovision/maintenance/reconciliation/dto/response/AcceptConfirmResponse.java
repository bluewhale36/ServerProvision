package com.example.serverprovision.maintenance.reconciliation.dto.response;

import com.example.serverprovision.global.marker.ContentAcceptNotice;

import java.util.List;
import java.util.Optional;

/**
 * 내용 변경 수용의 확인 창이 보일 것.
 *
 * @param expectedName 확인 창에 정확히 입력해야 하는 자원명
 * @param notice       수용하면 함께 바뀌는 것의 안내 문장. 없으면 {@code null}
 * @param impacts      그 변화가 다른 것에 미치는 영향 문장들. 없으면 비어 있다
 */
public record AcceptConfirmResponse(String expectedName, String notice, List<String> impacts) {

	public static AcceptConfirmResponse of(String expectedName, Optional<ContentAcceptNotice> notice) {
		return new AcceptConfirmResponse(expectedName,
				notice.map(ContentAcceptNotice::change).orElse(null),
				notice.map(ContentAcceptNotice::impacts).orElse(List.of()));
	}
}
