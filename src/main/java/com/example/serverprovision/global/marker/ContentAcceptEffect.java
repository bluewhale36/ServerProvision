package com.example.serverprovision.global.marker;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 내용 변경 수용에 따라 그 자원의 도메인에서 함께 바뀌어야 하는 것. 자원 종류마다 도메인이 구현해 끼우는 확장점이다.
 * 구현이 없는 자원 종류는 지문만 갱신된다. 안내와 실행을 한 구현에 두어 확인 창의 문장과 실제 결과가 갈라지지 않게 한다.
 */
public interface ContentAcceptEffect {

	ResourceType supportedType();

	/** 지금 수용하면 함께 바뀌는 것과 그 영향. 바뀌는 것이 없으면 비어 있다. 수용 확인 창이 보인다. */
	Optional<ContentAcceptNotice> noticeOf(Long resourceId);

	/** 지금은 수용할 수 없는 사유. 없으면 비어 있다. 수용 요청의 가드와 {@link #onAccepted} 가 함께 본다. */
	Optional<String> blockOf(Long resourceId);

	/**
	 * 수용 트랜잭션 안에서 돈다. 예외를 던지면 수용 전체가 되돌려진다.
	 *
	 * @param actor 수용을 요청한 계정
	 */
	void onAccepted(Long resourceId, String actor, LocalDateTime at);
}
