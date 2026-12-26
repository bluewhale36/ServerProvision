package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** HF73 — 정의서 삭제 안내의 할당 수가 자원 사용 깊이와 같은 기준으로 세는지 본다. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AssignmentUsageInspectorImplTest {

    private static final Long DEFINITION = 7L;

    @Mock SettingAssignmentSnapshotRepository assignmentRepository;
    @Mock ProvisioningProgressRepository progressRepository;

    private final List<SettingAssignmentSnapshot> active = new ArrayList<>();
    private final List<ProvisioningProgress> progresses = new ArrayList<>();
    private AssignmentUsageInspectorImpl inspector;

    @BeforeEach
    void setUp() {
        inspector = new AssignmentUsageInspectorImpl(new LiveAssignmentReader(assignmentRepository, progressRepository));
        given(assignmentRepository.findBySourceDefinitionRef_DefinitionIdAndSupersededAtIsNull(DEFINITION)).willReturn(active);
        given(progressRepository.findAllByGuestServer_IdIn(anyList())).willReturn(progresses);
    }

    @Test
    @DisplayName("개시 전, 진행 중, 실패한 서버의 할당은 센다")
    void countsAssignmentsThatCanStillBeUsed() {
        notStarted(false);
        started(false, false, false);
        started(false, true, false);

        assertThat(inspector.countReferencing(DEFINITION)).isEqualTo(3);
    }

    @Test
    @DisplayName("완료된 서버의 할당은 세지 않는다")
    void completedServerIsNotCounted() {
        started(true, false, false);
        notStarted(false);

        assertThat(inspector.countReferencing(DEFINITION)).isEqualTo(1);
    }

    @Test
    @DisplayName("회수된 서버의 할당은 개시 전이든 뒤든 세지 않는다")
    void decommissionedServerIsNotCounted() {
        notStarted(true);
        started(false, false, true);

        assertThat(inspector.countReferencing(DEFINITION)).isZero();
    }

    @Test
    @DisplayName("할당이 없으면 0 이고 진행을 읽지 않는다")
    void noAssignment() {
        assertThat(inspector.countReferencing(DEFINITION)).isZero();
        verify(progressRepository, never()).findAllByGuestServer_IdIn(anyList());
    }

    private void notStarted(boolean decommissioned) {
        active.add(assignment(guest(decommissioned), null));
    }

    private void started(boolean completed, boolean failed, boolean decommissioned) {
        GuestServer guest = guest(decommissioned);
        active.add(assignment(guest, LocalDateTime.now()));
        ProvisioningProgress progress = Mockito.mock(ProvisioningProgress.class);
        given(progress.getGuestServer()).willReturn(guest);
        given(progress.isCompleted()).willReturn(completed);
        given(progress.isFailed()).willReturn(failed);
        progresses.add(progress);
    }

    private static GuestServer guest(boolean decommissioned) {
        GuestServer guest = Mockito.mock(GuestServer.class);
        given(guest.getId()).willReturn(UUID.randomUUID());
        given(guest.isDecommissioned()).willReturn(decommissioned);
        return guest;
    }

    private static SettingAssignmentSnapshot assignment(GuestServer guest, LocalDateTime consumedAt) {
        SettingAssignmentSnapshot assignment = Mockito.mock(SettingAssignmentSnapshot.class);
        given(assignment.getGuestServer()).willReturn(guest);
        given(assignment.getConsumedAt()).willReturn(consumedAt);
        return assignment;
    }
}
