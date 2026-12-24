package com.example.serverprovision.maintenance.reconciliation.service;

import com.example.serverprovision.global.marker.ContentAcceptHistory;
import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.maintenance.reconciliation.entity.Drift;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftHandlingAction;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * 수용으로 닫힌 내용 변경 드리프트 가운데 가장 늦은 것의 시각으로 답한다.
 * 내용이 등록 때로 돌아와 스스로 닫힌 드리프트는 수용이 아니라 세지 않는다. 드리프트는 지우지 않으므로 답이 사라지지 않는다.
 */
@Component
@RequiredArgsConstructor
public class DriftContentAcceptHistory implements ContentAcceptHistory {

	private final DriftRepository driftRepository;

	@Override
	@Transactional(readOnly = true)
	public Optional<Instant> lastAcceptedAt(ResourceType resourceType, Long resourceId) {
		return driftRepository.findFirstByResourceTypeAndResourceIdAndKindAndResolvedByOrderByResolvedAtDesc(
				resourceType, resourceId, DriftKind.HASH_MISMATCH, DriftHandlingAction.ACCEPT_HASH)
				.map(Drift::getResolvedAt);
	}
}
