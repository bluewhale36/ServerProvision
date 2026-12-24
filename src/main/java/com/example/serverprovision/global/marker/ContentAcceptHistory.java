package com.example.serverprovision.global.marker;

import java.time.Instant;
import java.util.Optional;

/**
 * 자원의 내용 변경을 마지막으로 수용한 때를 묻는 확장점. 점검 영역이 수용 기록으로 답한다.
 * 수용 전에 그 자원을 두고 모은 것(BIOS 자료)이 지금 내용의 것인지 가릴 때 쓴다.
 */
public interface ContentAcceptHistory {

	/** 수용한 적이 없으면 빈 값이다. */
	Optional<Instant> lastAcceptedAt(ResourceType resourceType, Long resourceId);
}
