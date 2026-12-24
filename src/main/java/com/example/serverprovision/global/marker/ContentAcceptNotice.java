package com.example.serverprovision.global.marker;

import java.util.List;

/**
 * 내용 변경을 수용하면 그 자원의 도메인에서 함께 바뀌는 것. 수용 확인 창이 보인다.
 *
 * @param change  함께 바뀌는 것 한 문장
 * @param impacts 그 변화가 다른 것(템플릿, 정의서, 진행 중인 서버)에 미치는 영향 문장들. 없으면 비어 있다
 */
public record ContentAcceptNotice(String change, List<String> impacts) {

	public ContentAcceptNotice {
		impacts = List.copyOf(impacts);
	}
}
