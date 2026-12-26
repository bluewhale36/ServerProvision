package com.example.serverprovision.provisioning.usage;

import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.global.lifecycle.RunningResourceProbe;
import com.example.serverprovision.global.lifecycle.RunningResources;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.service.FirmwareResolver;
import com.example.serverprovision.provisioning.assignment.service.LiveAssignmentReader;
import com.example.serverprovision.provisioning.assignment.vo.LiveAssignment;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 진행 중인 서버의 계획에 든 자원(HF74).
 *
 * <p>할당이 지목한 자원에, 최신을 고른 할당이 굽는 펌웨어를 더한다. 이미 굽기를 시작한 쪽은 굽기 기록의 펌웨어이고,
 * 아직이면 지금의 최신이다. 굽는 동안 새 펌웨어가 최신이 되어도 그 서버는 새것을 굽지 않는다.</p>
 */
@Component
@RequiredArgsConstructor
public class RunningProvisioningResources implements RunningResourceProbe {

	private static final Set<ProvisioningStatus> FLASHING_OR_FLASHED =
			EnumSet.of(ProvisioningStatus.RUNNING, ProvisioningStatus.SUCCEEDED);

	private final LiveAssignmentReader liveAssignments;
	private final ReferencedResourceReader references;
	private final FirmwareResolver firmwareResolver;
	private final GuestServerDetailRepository guestServerDetailRepository;
	private final ProvisioningHistoryRepository historyRepository;

	@Override
	@Transactional(readOnly = true)
	public RunningResources current() {
		return new RunningResources(liveAssignments.all().stream()
				.filter(LiveAssignment::running)
				.map(LiveAssignment::assignment)
				.flatMap(this::plannedBy)
				.collect(Collectors.toSet()));
	}

	private Stream<ResourceKey> plannedBy(SettingAssignmentSnapshot assignment) {
		return Stream.concat(references.of(assignment),
				assignment.processRequestOf(BasicUpdateRequest.class)
						.filter(BasicUpdateRequest::picksLatest)
						.stream()
						.flatMap(firmware -> latestFirmwareOf(assignment.getGuestServer().getId(), firmware)));
	}

	private Stream<ResourceKey> latestFirmwareOf(UUID guestId, BasicUpdateRequest firmware) {
		Map<ResourceType, ResourceKey> flashed = flashedBy(guestId);
		Stream<ResourceKey> notStarted = guestServerDetailRepository.findByServerIdWithBoardModel(guestId).stream()
				.flatMap(detail -> firmwareResolver.latestPicksOf(firmware, detail.getBoardModel().getId()).stream())
				.filter(pick -> !flashed.containsKey(pick.resourceType()));
		return Stream.concat(flashed.values().stream(), notStarted);
	}

	/** 굽는 중이거나 구운 펌웨어. 실패로 닫힌 기록은 재시도가 다시 고르므로 넣지 않는다. */
	private Map<ResourceType, ResourceKey> flashedBy(UUID guestId) {
		Map<ResourceType, ResourceKey> flashed = new EnumMap<>(ResourceType.class);
		historyRepository.findAllByServerIdOrderByStartedAt(guestId).stream()
				.filter(ProvisioningHistory::isFlashRecord)
				.filter(row -> FLASHING_OR_FLASHED.contains(row.getStatus()) && row.flashFirmwareId() != null)
				.forEach(row -> {
					ResourceType type = FirmwareAxis.of(row.getStepCode()).getResourceType();
					flashed.put(type, new ResourceKey(type, row.flashFirmwareId()));
				});
		return flashed;
	}
}
