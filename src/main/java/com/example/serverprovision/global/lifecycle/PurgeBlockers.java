package com.example.serverprovision.global.lifecycle;

import com.example.serverprovision.global.marker.ResourceType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/** 등록된 {@link PurgeBlocker} 를 자원 종류로 걸러 묻는다. 사유 문장은 자원 도메인의 가드가 조립한다. */
@Component
@RequiredArgsConstructor
public class PurgeBlockers {

	private final List<PurgeBlocker> blockers;

	/** 그 자원을 참조하는 기록의 명사구들. 비어 있으면 영구 삭제를 막는 참조가 없다. */
	public List<String> remainingReferences(ResourceType type, Long resourceId) {
		return blockers.stream()
				.filter(blocker -> blocker.guards() == type)
				.map(blocker -> blocker.remainingReference(resourceId))
				.filter(Objects::nonNull)
				.toList();
	}
}
