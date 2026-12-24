package com.example.serverprovision.provisioning.usage;

import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.provisioning.assignment.entity.AssignedProcessSnapshot;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import com.example.serverprovision.provisioning.setting.service.reference.ProcessReferenceInspector;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * MK4-2 — 자원 사용 깊이 조회의 구현.
 *
 * <p>자원 참조는 정의서와 할당 스냅샷 모두 {@code payload_json} 안에 있고 역방향 인덱스가 없다.
 * 그래서 <b>질의 시점에 한 번 순회해</b> "쓰이는 자원 → 깊이" 표를 만들고 그 표를 조회한다.
 * BIOS 세팅 템플릿처럼 파생 조인 테이블을 두는 선례가 있지만, 그것은 외래 키로 삭제를 막아야 해서
 * 만든 것이고 여기는 읽기 전용 판정이다. 정의서는 사람이 손으로 쓰는 규모라 순회 비용이 스키마 ·
 * 백필 · 쓰기 배선을 늘리는 비용보다 작다.</p>
 *
 * <p>규모가 커져 순회가 부담이 되면 파생 참조 테이블로 옮긴다. 순회가
 * {@link ProcessReferenceInspector} 뒤에 있으므로 호출부를 바꾸지 않고 교체할 수 있다.</p>
 */
@Service
@RequiredArgsConstructor
public class ResourceUsageQueryImpl implements ResourceUsageQuery {

	private final SettingDefinitionRepository definitionRepository;
	private final SettingAssignmentSnapshotRepository assignmentRepository;
	private final ProvisioningProgressRepository progressRepository;
	private final List<ProcessReferenceInspector> inspectors;

	@Override
	@Transactional(readOnly = true)
	public Map<ResourceKey, ResourceUsageLevel> levelsOf(Collection<ResourceKey> keys) {
		if (keys == null || keys.isEmpty()) {
			return Map.of();
		}
		Set<ResourceKey> wanted = new HashSet<>(keys);
		Map<ResourceKey, ResourceUsageLevel> found = new HashMap<>();

		collectFromDefinitions(wanted, found);
		collectFromAssignments(wanted, found);

		// 요청한 키는 빠짐없이 담아 돌려준다 — 호출부가 없는 키를 널로 다루지 않게 한다.
		Map<ResourceKey, ResourceUsageLevel> result = new HashMap<>();
		for (ResourceKey key : wanted) {
			result.put(key, found.getOrDefault(key, ResourceUsageLevel.NONE));
		}
		return result;
	}

	/** 살아 있는 정의서가 지목한 자원 — 최소 {@code DEFINED}. */
	private void collectFromDefinitions(Set<ResourceKey> wanted, Map<ResourceKey, ResourceUsageLevel> found) {
		Map<Object, ProcessReferenceInspector> byType = inspectorsByType();
		for (SettingDefinition definition : definitionRepository.findAllByIsDeletedFalseOrderByIdAsc()) {
			for (SettingProcess process : definition.getProcesses()) {
				ProcessReferenceInspector inspector = byType.get(process.getProcessType());
				if (inspector == null) continue;
				for (ResourceKey key : inspector.referencedResources(process.getPayload().request())) {
					raise(wanted, found, key, ResourceUsageLevel.DEFINED);
				}
			}
		}
	}

	/**
	 * 서버에 걸려 있는 할당 가운데 앞으로 쓰일 수 있는 것이 지목한 자원. 깊이는 {@link #levelOf} 가 정한다.
	 *
	 * <p>대체된 할당({@code supersededAt} 존재)은 조회에서부터 빠진다. 그 스냅샷은 더 이상 그 서버가 따르는
	 * 계약이 아니다. 완료와 회수는 할당을 대체하지 않으므로 여기서 거른다(HF65).</p>
	 */
	private void collectFromAssignments(Set<ResourceKey> wanted, Map<ResourceKey, ResourceUsageLevel> found) {
		List<SettingAssignmentSnapshot> active = assignmentRepository.findBySupersededAtIsNull();
		if (active.isEmpty()) return;

		Map<UUID, ProvisioningProgress> progressByGuest = progressOfConsumed(active);
		Map<Object, ProcessReferenceInspector> byType = inspectorsByType();

		for (SettingAssignmentSnapshot assignment : active) {
			Optional<ResourceUsageLevel> level =
					levelOf(assignment, progressByGuest.get(assignment.getGuestServer().getId()));
			if (level.isEmpty()) continue;
			for (AssignedProcessSnapshot process : assignment.getProcesses()) {
				ProcessReferenceInspector inspector = byType.get(process.getProcessType());
				if (inspector == null) continue;
				for (ResourceKey key : inspector.referencedResources(process.getPayload().request())) {
					raise(wanted, found, key, level.get());
				}
			}
		}
	}

	/**
	 * 할당 하나가 자원을 쓰는 깊이. 다시 쓰이지 않는 할당은 비어 있다(HF65).
	 *
	 * <p>회수된 서버는 개시와 할당이 막히고 다시 등록하면 새 서버가 된다. 완료된 진행은 다시 개시되지 않는다
	 * ({@code ProvisioningProgress.isStartableWith}). 실패한 진행은 재시도가 같은 할당으로 이어 가므로 할당으로 센다.</p>
	 */
	private static Optional<ResourceUsageLevel> levelOf(SettingAssignmentSnapshot assignment, ProvisioningProgress progress) {
		if (assignment.getGuestServer().isDecommissioned()) return Optional.empty();
		if (progress == null) return Optional.of(ResourceUsageLevel.ASSIGNED);
		if (progress.isCompleted()) return Optional.empty();
		if (progress.isFailed()) return Optional.of(ResourceUsageLevel.ASSIGNED);
		return Optional.of(ResourceUsageLevel.RUNNING);
	}

	/** 소비된 할당이 걸린 서버의 진행. 소비 전 할당은 진행이 있어도 아직 그 할당을 쓰지 않았으므로 읽지 않는다. */
	private Map<UUID, ProvisioningProgress> progressOfConsumed(List<SettingAssignmentSnapshot> active) {
		List<UUID> consumed = active.stream()
				.filter(assignment -> assignment.getConsumedAt() != null)
				.map(assignment -> assignment.getGuestServer().getId())
				.distinct()
				.toList();
		if (consumed.isEmpty()) return Map.of();
		return progressRepository.findAllByGuestServer_IdIn(consumed).stream()
				.collect(Collectors.toMap(progress -> progress.getGuestServer().getId(), Function.identity()));
	}

	/** 관심 있는 자원만, 더 깊은 사용으로만 올린다. */
	private static void raise(Set<ResourceKey> wanted, Map<ResourceKey, ResourceUsageLevel> found,
			ResourceKey key, ResourceUsageLevel level) {
		if (key == null || key.resourceId() == null || !wanted.contains(key)) return;
		found.merge(key, level, ResourceUsageLevel::deeper);
	}

	private Map<Object, ProcessReferenceInspector> inspectorsByType() {
		return inspectors.stream().collect(Collectors.toUnmodifiableMap(
				ProcessReferenceInspector::target, Function.identity()));
	}

	/** 진단 · 테스트용 — 등록된 검사기 수. */
	List<ProcessReferenceInspector> registeredInspectors() {
		return new ArrayList<>(inspectors);
	}
}
