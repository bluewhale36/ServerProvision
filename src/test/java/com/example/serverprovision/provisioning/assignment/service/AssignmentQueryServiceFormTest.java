package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.provisioning.setting.vo.RequiredBoardModels;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentFormResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.DefinitionOptionResponse;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * {@link AssignmentQueryService#assignmentForm} 단위 — 화면 1 차 차단 재료 (U3-5-a).
 *
 * <p>여기서 확인하는 것은 <b>두 층이 갈린다</b>는 것이다. 회수는 폼 자체를 닫는 사유라 응답의
 * {@code serverBlockReason} 에 오고, 하드웨어 불일치는 정의서마다 결과가 달라 옵션별 사유에 온다.
 * 그리고 잠긴 옵션이 <b>목록에서 사라지지 않는다</b> — 사라지면 운영자가 이유를 알 수 없다.</p>
 */
@ExtendWith(MockitoExtension.class)
class AssignmentQueryServiceFormTest {

    @Mock com.example.serverprovision.execution.collection.service.BiosCollectionGuard biosCollectionGuard;   // 기본 mock 은 빈 값이라 BIOS 자료 수집의 잠금이 없다

    @Mock BiosSettingApplicability biosSettingApplicability;   // 기본 mock 은 빈 값이라 BIOS 설정 사유가 없다
    @Mock RaidCardRequirementReader raidCardReader;   // R20 — 기본 mock = RAID 단계 없음 · 인벤토리 미수집

    @Mock SettingAssignmentSnapshotRepository assignmentRepository;
    @Mock GuestServerRepository guestServerRepository;
    @Mock GuestServerDetailRepository guestServerDetailRepository;
    @Mock BoardModelRepository boardModelRepository;

    @InjectMocks AssignmentQueryService service;

    private static final UUID GUEST = UUID.randomUUID();

    private GuestServer server(boolean decommissioned) {
        GuestServer server = GuestServer.builder().build();
        ReflectionTestUtils.setField(server, "id", GUEST);
        if (decommissioned) {
            server.decommission(LocalDateTime.now());
        }
        return server;
    }

    private void givenServerBoard(Long boardId, String boardName) {
        BoardModel board = mock(BoardModel.class);
        lenient().when(board.getId()).thenReturn(boardId);
        lenient().when(board.getModelName()).thenReturn(boardName);
        GuestServerDetail detail = mock(GuestServerDetail.class);
        lenient().when(detail.getBoardModel()).thenReturn(board);
        given(guestServerDetailRepository.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.of(detail));
    }

    /** 보드를 요구하지 않는 정의서(AUTO) 와 3 번 보드를 요구하는 정의서 둘. */
    private List<SettingSummaryResponse> twoDefinitions() {
        return List.of(
                new SettingSummaryResponse(1L, "web-standard", List.of(SettingProcessType.OS_INSTALLATION),
                        false, true, false, LocalDateTime.now(), null),
                new SettingSummaryResponse(2L, "bios-ms03", List.of(SettingProcessType.BASIC_SETTING),
                        false, true, false, LocalDateTime.now(), new RequiredBoardModels(List.of(new RequiredBoardModels.Board(3L, "MS03-CE0")))));
    }

    @Test
    @DisplayName("보드가 다르면 그 정의서만 잠기고 목록에서 사라지지 않는다")
    void form_boardMismatch_locksOnlyThatOption() {
        given(guestServerRepository.findById(GUEST)).willReturn(Optional.of(server(false)));
        givenServerBoard(9L, "X11SPM");

        AssignmentFormResponse form = service.assignmentForm(GUEST, twoDefinitions());

        assertThat(form.blocked()).isFalse();
        assertThat(form.options()).hasSize(2);        // 잠긴 것도 남는다
        assertThat(form.hasSelectable()).isTrue();

        DefinitionOptionResponse open = form.options().get(0);
        DefinitionOptionResponse locked = form.options().get(1);
        assertThat(open.blocked()).isFalse();
        assertThat(locked.blocked()).isTrue();
        assertThat(locked.blockReason()).contains("MS03-CE0").contains("X11SPM");
    }

    @Test
    @DisplayName("보드가 맞으면 둘 다 고를 수 있다")
    void form_matchingBoard_allSelectable() {
        given(guestServerRepository.findById(GUEST)).willReturn(Optional.of(server(false)));
        givenServerBoard(3L, "MS03-CE0");

        AssignmentFormResponse form = service.assignmentForm(GUEST, twoDefinitions());

        assertThat(form.options()).allMatch(option -> !option.blocked());
        assertThat(form.options()).allMatch(option -> !option.unverified());
    }

    @Test
    @DisplayName("하드웨어 수집 전이면 막지 않되 '대조 못 함' 표식을 단다 — 조용히 통과시키지 않는다")
    void form_unknownHardware_marksUnverified() {
        given(guestServerRepository.findById(GUEST)).willReturn(Optional.of(server(false)));
        given(guestServerDetailRepository.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.empty());

        AssignmentFormResponse form = service.assignmentForm(GUEST, twoDefinitions());

        assertThat(form.hasSelectable()).isTrue();
        assertThat(form.options().get(0).unverified()).isFalse();   // 요구 보드가 없으면 대조할 것도 없다
        assertThat(form.options().get(1).unverified()).isTrue();    // 요구하는데 서버를 모른다
    }

    @Test
    @DisplayName("회수된 서버는 폼 자체를 닫는 사유가 나오고, 그 문구는 엔티티가 만든 것이다")
    void form_decommissioned_blocksWholeForm() {
        GuestServer decommissioned = server(true);
        given(guestServerRepository.findById(GUEST)).willReturn(Optional.of(decommissioned));
        given(guestServerDetailRepository.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.empty());

        AssignmentFormResponse form = service.assignmentForm(GUEST, twoDefinitions());

        assertThat(form.blocked()).isTrue();
        assertThat(form.serverBlockReason()).isEqualTo(decommissioned.assignBlockReason());
        // 옵션도 전부 잠긴다 — 화면은 폼을 닫으므로 쓰이지 않지만 판정은 일관되어야 한다.
        assertThat(form.hasSelectable()).isFalse();
    }

    // ── BIOS 설정 ──────────────────────────────────────────────────

    private static final String BIOS_BLOCKED =
            "BIOS 세팅 템플릿(표준 BIOS)이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";

    @Test
    @DisplayName("BIOS 설정을 적용할 수 없는 정의서만 잠기고 판정이 낸 문장이 그대로 사유다. 할당 가드와 같은 판정이다")
    void form_biosSettingBlocked_locksOnlyThatOption() {
        given(guestServerRepository.findById(GUEST)).willReturn(Optional.of(server(false)));
        givenServerBoard(3L, "MS03-CE0");
        given(biosSettingApplicability.assignBlockReason(1L, 3L)).willReturn(Optional.empty());
        given(biosSettingApplicability.assignBlockReason(2L, 3L)).willReturn(Optional.of(BIOS_BLOCKED));

        AssignmentFormResponse form = service.assignmentForm(GUEST, twoDefinitions());

        assertThat(form.blocked()).isFalse();
        assertThat(form.options().get(0).blocked()).isFalse();
        DefinitionOptionResponse locked = form.options().get(1);
        assertThat(locked.blocked()).isTrue();
        assertThat(locked.blockReason()).isEqualTo(BIOS_BLOCKED);
        assertThat(form.hasSelectable()).isTrue();
    }

    @Test
    @DisplayName("하드웨어 수집 전이면 정의서마다 메인보드 없이 BIOS 설정 판정을 묻는다")
    void form_unknownHardware_asksBiosSettingWithoutBoard() {
        given(guestServerRepository.findById(GUEST)).willReturn(Optional.of(server(false)));
        given(guestServerDetailRepository.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.empty());

        service.assignmentForm(GUEST, twoDefinitions());

        org.mockito.Mockito.verify(biosSettingApplicability).assignBlockReason(1L, null);
        org.mockito.Mockito.verify(biosSettingApplicability).assignBlockReason(2L, null);
    }

    // ── R20 — RAID 카드 축 ──────────────────────────────────────────────────

    private static final com.example.serverprovision.provisioning.assignment.vo.RequiredRaidCard MEGARAID =
            new com.example.serverprovision.provisioning.assignment.vo.RequiredRaidCard(2L, "1000:9361", "MegaRAID 9361-8i", true);

    private static com.example.serverprovision.execution.engine.raid.RaidInventory inventory(String subsystem, String model) {
        return new com.example.serverprovision.execution.engine.raid.RaidInventory(
                new com.example.serverprovision.execution.engine.raid.DetectedRaidCard(null, subsystem, model, "1.0"),
                List.of(), List.of());
    }

    @Test
    @DisplayName("R20 — 카드가 다르면 그 정의서만 잠기고 사유가 지정 · 감지 카드를 함께 알린다")
    void form_raidCardMismatch_locksOnlyThatOption() {
        given(guestServerRepository.findById(GUEST)).willReturn(Optional.of(server(false)));
        givenServerBoard(3L, "MS03-CE0");
        given(raidCardReader.requiredByDefinition(List.of(1L, 2L))).willReturn(java.util.Map.of(1L, MEGARAID));
        given(raidCardReader.inventoryOf(org.mockito.ArgumentMatchers.any())).willReturn(inventory("1458:3008", "SAS3008"));

        AssignmentFormResponse form = service.assignmentForm(GUEST, twoDefinitions());

        DefinitionOptionResponse cardLocked = form.options().get(0);
        assertThat(cardLocked.blocked()).isTrue();
        assertThat(cardLocked.blockReason()).isEqualTo(
                "본 게스트 서버의 RAID 카드(SAS3008, 1458:3008)와 정의서의 RAID 카드(MegaRAID 9361-8i, 1000:9361)가 호환되지 않습니다.");
        assertThat(form.options().get(1).blocked()).isFalse();   // RAID 단계가 없는 정의서는 카드와 무관
    }

    @Test
    @DisplayName("R20 — RAID 인벤토리만 없으면 막지 않되 카드 미확인 사유로 대조 전 표식")
    void form_raidInventoryUncollected_marksUnverifiedWithReason() {
        given(guestServerRepository.findById(GUEST)).willReturn(Optional.of(server(false)));
        givenServerBoard(3L, "MS03-CE0");
        given(raidCardReader.requiredByDefinition(List.of(1L, 2L))).willReturn(java.util.Map.of(1L, MEGARAID));

        AssignmentFormResponse form = service.assignmentForm(GUEST, twoDefinitions());

        DefinitionOptionResponse option = form.options().get(0);
        assertThat(option.blocked()).isFalse();
        assertThat(option.unverifiedReason())
                .isEqualTo("이 정의서는 RAID 카드 MegaRAID 9361-8i 전용인데 이 서버의 RAID 카드는 아직 확인되지 않았습니다.");
    }

    @Test
    @DisplayName("R20 — 이미 든 할당의 카드가 서버와 다르면 경고 배너 사유가 나온다(보드만 보던 것을 하드웨어 축 전부로)")
    void plannedPhases_raidCardMismatch_warns() {
        GuestServer server = server(false);
        givenServerBoard(3L, "MS03-CE0");
        var raid = new com.example.serverprovision.provisioning.setting.dto.request.RaidConfigurationRequest(
                2L, List.of(), com.example.serverprovision.provisioning.setting.dto.request.VolumePriorityRuleRequest.defaults(), null);
        var process = mock(com.example.serverprovision.provisioning.assignment.entity.AssignedProcessSnapshot.class);
        given(process.getPayload()).willReturn(new com.example.serverprovision.provisioning.setting.vo.ProcessPayload(raid));
        var snapshot = mock(com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot.class);
        var ref = mock(com.example.serverprovision.provisioning.assignment.vo.SourceDefinitionRef.class);
        given(ref.getDefinitionName()).willReturn("db-raid");
        given(snapshot.getSourceDefinitionRef()).willReturn(ref);
        given(snapshot.getGuestServer()).willReturn(server);
        given(snapshot.getProcesses()).willReturn(List.of(process));
        given(snapshot.getOwnedPhases()).willReturn(com.example.serverprovision.provisioning.assignment.vo.OwnedPhases.empty());
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.of(snapshot));
        given(raidCardReader.requiredOf(org.mockito.ArgumentMatchers.<List<com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest>>any()))
                .willReturn(MEGARAID);
        given(raidCardReader.inventoryOf(org.mockito.ArgumentMatchers.any())).willReturn(inventory("1458:3008", "SAS3008"));

        assertThat(service.plannedPhasesOf(GUEST).hardwareMismatchReason()).isEqualTo(
                "본 게스트 서버의 RAID 카드(SAS3008, 1458:3008)와 정의서의 RAID 카드(MegaRAID 9361-8i, 1000:9361)가 호환되지 않습니다.");
    }
    @Test
    @DisplayName("BIOS 자료 수집이 막는 서버는 폼 자체를 닫는 사유가 나온다. 회수가 아닌 서버에서만 수집의 사유를 묻는다")
    void form_biosCollection_closesTheForm() {
        given(guestServerRepository.findById(GUEST)).willReturn(Optional.of(server(false)));
        givenServerBoard(3L, "MS03-CE0");
        given(biosCollectionGuard.assignAndStartBlockReason(GUEST))
                .willReturn(Optional.of("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));

        AssignmentFormResponse form = service.assignmentForm(GUEST, twoDefinitions());

        assertThat(form.blocked()).isTrue();
        assertThat(form.serverBlockReason()).isEqualTo("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
    }

}
