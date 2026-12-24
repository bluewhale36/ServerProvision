package com.example.serverprovision.maintenance.reconciliation.service;

import com.example.serverprovision.global.marker.ContentChangeProbe;
import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftStatus;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 닫히지 않은 내용 변경 드리프트로 답한다. 보관 중인 것도 닫히지 않은 것이다.
 * 보관은 운영자가 알면서 미룬 것이지 내용을 확인한 것이 아니기 때문이다.
 */
@Component
@RequiredArgsConstructor
public class DriftContentChangeProbe implements ContentChangeProbe {

	private final DriftRepository driftRepository;

	@Override
	@Transactional(readOnly = true)
	public boolean isContentChanged(ResourceType resourceType, Long resourceId) {
		return driftRepository.findFirstByResourceTypeAndResourceIdAndKindAndStatusNot(
				resourceType, resourceId, DriftKind.HASH_MISMATCH, DriftStatus.RESOLVED).isPresent();
	}
}
