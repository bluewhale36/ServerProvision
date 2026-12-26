package com.example.serverprovision.global.lifecycle;

import com.example.serverprovision.global.lifecycle.exception.ResourceInUseException;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.ResourceKey;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 진행 중인 프로비저닝이 쓰는 자원들(HF74). 휴지통 이동을 막는 사유 문장을 여기서만 만든다.
 */
public record RunningResources(Set<ResourceKey> keys) {

	public RunningResources {
		keys = Set.copyOf(keys);
	}

	/** @param subject 막히는 대상을 조사까지 붙인 말. 예: "이 펌웨어를" */
	public static String blockReason(String subject) {
		return subject + " 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
	}

	public Set<Long> idsOf(ResourceType type) {
		return keys.stream().filter(key -> key.resourceType() == type).map(ResourceKey::resourceId).collect(Collectors.toSet());
	}

	/** 휴지통 이동이 막힌 자원과 그 사유. 막히지 않은 자원은 싣지 않는다. */
	public Map<Long, String> blockReasons(ResourceType type, Collection<Long> ids, String subject) {
		Set<Long> running = idsOf(type);
		return ids.stream().distinct().filter(running::contains)
				.collect(Collectors.toMap(Function.identity(), id -> blockReason(subject)));
	}

	public void rejectIfRunning(ResourceType type, Long id, String subject) {
		if (keys.contains(new ResourceKey(type, id))) {
			throw new ResourceInUseException(blockReason(subject));
		}
	}
}
