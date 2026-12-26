package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.assignment.entity.AssignedProcessSnapshot;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.vo.FrozenBiosSettings;
import com.example.serverprovision.provisioning.assignment.vo.FrozenBiosSettings.FrozenBiosTemplate;
import com.example.serverprovision.provisioning.assignment.vo.LiveAssignment;
import com.example.serverprovision.provisioning.assignment.vo.OwnedPhases;
import com.example.serverprovision.provisioning.assignment.vo.SourceDefinitionRef;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** HF74 — 진행 중인 서버가 쓰는 템플릿은 할당할 때 얼린 것 가운데 그 서버의 메인보드 몫이다. */
class RunningTemplateUseProbeTest {

    private static final long BOARD = 6L;
    private static final long OTHER_BOARD = 7L;

    private final LiveAssignmentReader liveAssignments = mock(LiveAssignmentReader.class);
    private final GuestServerDetailRepository details = mock(GuestServerDetailRepository.class);
    private final RunningTemplateUseProbe probe = new RunningTemplateUseProbe(liveAssignments, details);
    private SettingAssignmentSnapshot assignment;

    @BeforeEach
    void setUp() {
        UUID guestId = UUID.randomUUID();
        GuestServer guest = mock(GuestServer.class);
        given(guest.getId()).willReturn(guestId);
        GuestServerDetail detail = mock(GuestServerDetail.class);
        given(detail.getBoardModel()).willReturn(BoardModel.builder().id(BOARD).build());
        given(details.findByServerIdWithBoardModel(guestId)).willReturn(Optional.of(detail));

        AssignedProcessSnapshot process = mock(AssignedProcessSnapshot.class);
        given(process.getFrozenBiosSettings()).willReturn(new FrozenBiosSettings(List.of(
                new FrozenBiosTemplate(1L, BOARD, mock(BiosSettingValues.class)),
                new FrozenBiosTemplate(2L, OTHER_BOARD, mock(BiosSettingValues.class)))));
        assignment = SettingAssignmentSnapshot.create(guest, new SourceDefinitionRef(3L, "표준"), OwnedPhases.empty());
        assignment.addProcess(process);
    }

    private void live(boolean running) {
        given(liveAssignments.all()).willReturn(List.of(new LiveAssignment(assignment, running)));
    }

    @Test
    @DisplayName("그 서버의 메인보드 몫 템플릿이면 쓰는 중이다. 다른 메인보드 몫과 무관한 템플릿은 아니다")
    void usesOnlyItsBoardTemplate() {
        live(true);

        assertThat(probe.isUsedByRunningServer(1L)).isTrue();
        assertThat(probe.isUsedByRunningServer(2L)).isFalse();
        assertThat(probe.isUsedByRunningServer(99L)).isFalse();
    }

    @Test
    @DisplayName("진행 중이 아닌 서버의 할당은 보지 않는다")
    void notRunning() {
        live(false);

        assertThat(probe.isUsedByRunningServer(1L)).isFalse();
    }
}
