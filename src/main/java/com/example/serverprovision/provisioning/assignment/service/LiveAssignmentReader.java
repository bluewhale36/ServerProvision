package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.assignment.vo.LiveAssignment;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 대체되지 않은 할당 가운데 앞으로 쓰일 수 있는 것만 고른다(HF65, HF73).
 *
 * <p>완료와 회수는 할당을 대체하지 않아 조회만으로는 걸러지지 않는다. 자원 사용 깊이와 정의서 삭제 안내의 할당 수가
 * 이 판정을 함께 쓴다. 트랜잭션은 부르는 쪽이 연다.</p>
 */
@Component
@RequiredArgsConstructor
public class LiveAssignmentReader {

    private final SettingAssignmentSnapshotRepository assignmentRepository;
    private final ProvisioningProgressRepository progressRepository;

    public List<LiveAssignment> all() {
        return liveOf(assignmentRepository.findBySupersededAtIsNull());
    }

    public List<LiveAssignment> ofDefinition(Long definitionId) {
        return liveOf(assignmentRepository.findBySourceDefinitionRef_DefinitionIdAndSupersededAtIsNull(definitionId));
    }

    private List<LiveAssignment> liveOf(List<SettingAssignmentSnapshot> active) {
        Map<UUID, ProvisioningProgress> progressByGuest = progressOfConsumed(active);
        return active.stream()
                .map(assignment -> judge(assignment, progressByGuest.get(assignment.getGuestServer().getId())))
                .flatMap(Optional::stream)
                .toList();
    }

    /**
     * 다시 쓰이지 않는 할당은 비어 있다.
     *
     * <p>회수된 서버는 개시와 할당이 막히고 다시 등록하면 새 서버가 된다. 완료된 진행은 다시 개시되지 않는다
     * ({@code ProvisioningProgress.isStartableWith}). 실패한 진행은 재시도가 같은 할당으로 이어 가므로 남긴다.</p>
     */
    private static Optional<LiveAssignment> judge(SettingAssignmentSnapshot assignment, ProvisioningProgress progress) {
        if (assignment.getGuestServer().isDecommissioned()) return Optional.empty();
        if (progress == null) return Optional.of(new LiveAssignment(assignment, false));
        if (progress.isCompleted()) return Optional.empty();
        return Optional.of(new LiveAssignment(assignment, !progress.isFailed()));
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
}
