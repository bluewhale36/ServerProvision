package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.setting.BiosSettingTarget;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosRegistryResolver;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.support.BiosMaterialFixtures;
import com.example.serverprovision.support.BiosTemplateFixtures;
import org.junit.jupiter.api.BeforeEach;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.assignment.entity.AssignedProcessSnapshot;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.assignment.vo.FrozenBiosSettings;
import com.example.serverprovision.provisioning.assignment.vo.FrozenBiosSettings.FrozenBiosTemplate;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * E3-1 D-3 — 목표 공급. empty(창 밖)와 빈 목표(NO_TARGET)를 가르는 것, 그리고 <b>감지 보드와 일치하는 템플릿만</b>
 * 선언 순서로 병합하고 같은 속성은 뒤가 이긴다는 것을 고정한다 — 다른 보드의 AMI 키를 PATCH 하면 BMC 가
 * 거절하거나 엉뚱한 속성을 건드린다.
 */
@ExtendWith(MockitoExtension.class)
class BiosSettingResolutionProviderImplTest {

    private static final UUID GUEST = UUID.randomUUID();
    private static final long BOARD = 3L;

    @Mock SettingAssignmentSnapshotRepository assignmentRepository;
    @Mock GuestServerDetailRepository detailRepository;
    @Mock ProvisioningHistoryRepository historyRepository;
    @Mock BiosRepository biosRepository;
    @Mock BiosSettingTemplateRepository templateRepository;
    BiosSettingResolutionProviderImpl provider;

    private final BoardModel ms74 = BiosMaterialFixtures.board(BOARD, "MS74-HB0");
    private final BoardBIOS f32 = BiosMaterialFixtures.approvedFirmware(32L, ms74, "F32");
    private final BoardBIOS f33 = BiosMaterialFixtures.approvedFirmware(33L, ms74, "F33");
    private final BiosSettingTemplate forF32 = BiosTemplateFixtures.template(1L, "MS74 F32", f32, BiosTemplateFixtures.values("TER012", "ANSI"));
    private final BiosSettingTemplate forF33 = BiosTemplateFixtures.template(3L, "MS74 F33", f33, BiosTemplateFixtures.values("TER012", "VT100"));

    @BeforeEach
    void setUp() {
        provider = new BiosSettingResolutionProviderImpl(assignmentRepository, detailRepository, historyRepository,
                biosRepository, templateRepository, new BiosTemplateFirmwarePolicy(mock(BiosRegistryResolver.class)));
    }

    /** 굽기 완료로 닫힌 BIOS 굽기 행. firmwareId 가 null 이면 U10 전에 닫힌 행이다. 뒤에 전원 차단 사건 행(성공, 목표 없음)이 따른다. */
    private void flashed(Long firmwareId, String version) {
        ProvisioningHistory completed = row(ProvisioningStatus.SUCCEEDED, version, FlashLedger.FLASH_COMPLETED, firmwareId);
        ProvisioningHistory powerOff = row(ProvisioningStatus.SUCCEEDED, null, "power-off", null);
        given(historyRepository.findAllByServerIdOrderByStartedAt(GUEST)).willReturn(List.of(completed, powerOff));
    }

    private static ProvisioningHistory row(ProvisioningStatus status, String target, String origin, Long firmwareId) {
        ProvisioningHistory row = mock(ProvisioningHistory.class);
        org.mockito.Mockito.lenient().when(row.getStepCode()).thenReturn(FirmwareAxis.BIOS.getStep());
        org.mockito.Mockito.lenient().when(row.getStatus()).thenReturn(status);
        org.mockito.Mockito.lenient().when(row.isFlashRecord()).thenReturn(target != null);
        org.mockito.Mockito.lenient().when(row.flashFailureReason()).thenReturn(origin);
        org.mockito.Mockito.lenient().when(row.flashFirmwareId()).thenReturn(firmwareId);
        org.mockito.Mockito.lenient().when(row.flashTargetVersion()).thenReturn(target);
        return row;
    }

    /** F32 용 템플릿(id 1), 다른 보드 템플릿(id 2), F33 용 템플릿(id 3)을 얼린 할당. */
    private void assignedTwoVersions() {
        SettingAssignmentSnapshot active = snapshot(frozen(
                template(1L, BOARD, ordered("TER012", "ANSI")),
                template(2L, 9L, Map.of("Other", "x")),
                template(3L, BOARD, ordered("TER012", "VT100"))));
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.of(active));
        given(detailRepository.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.of(detail(BOARD)));
    }

    @Test
    @DisplayName("활성 할당이 없으면 empty — 창 밖(판정 대상 아님)")
    void noActiveAssignment_isEmpty() {
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.empty());

        assertThat(provider.resolveFor(GUEST)).isEmpty();
    }

    @Test
    @DisplayName("할당은 있어도 BASIC_SETTING 동결이 없으면 empty — 정의서에 BIOS 설정 단계가 없다")
    void assignmentWithoutBiosSettings_isEmpty() {
        SettingAssignmentSnapshot active = snapshot((FrozenBiosSettings) null);
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.of(active));

        assertThat(provider.resolveFor(GUEST)).isEmpty();
    }

    @Test
    @DisplayName("보드가 하나도 맞지 않으면 빈 목표 — 창 안이지만 할 일이 없다(NO_TARGET)")
    void noMatchingBoard_isEmptyTarget() {
        SettingAssignmentSnapshot active = snapshot(frozen(template(1L, 9L, Map.of("BootMode", "Legacy"))));
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.of(active));
        given(detailRepository.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.of(detail(BOARD)));

        Optional<BiosSettingTarget> target = provider.resolveFor(GUEST);

        assertThat(target).isPresent();
        assertThat(target.get().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("U10 — 굽기 완료 행이 기록한 구운 펌웨어(F33)를 선언한 템플릿 하나의 값만 보낸다. 뒤따른 전원 차단 사건 행은 보지 않고, 다른 보드 · 다른 버전 템플릿은 섞지 않는다")
    void sendsOnlyTemplateDeclaringFlashedFirmware() {
        assignedTwoVersions();
        flashed(33L, "F33");
        given(biosRepository.findById(33L)).willReturn(Optional.of(f33));
        given(templateRepository.findAllById(List.of(1L, 3L))).willReturn(List.of(forF32, forF33));

        BiosSettingTarget target = provider.resolveFor(GUEST).orElseThrow();

        assertThat(target.isBlocked()).isFalse();
        assertThat(target.attributes()).containsExactlyEntriesOf(Map.of("TER012", "VT100"));
    }

    @Test
    @DisplayName("U10 — U10 전에 닫힌 굽기 행(펌웨어 id 없음)은 그 보드에서 목표 버전이 같은 펌웨어로 찾는다")
    void legacyFlashRow_findsFirmwareByVersion() {
        assignedTwoVersions();
        flashed(null, "F32");
        given(biosRepository.findAllByBoardModel_Id(BOARD)).willReturn(List.of(f33, f32));
        given(templateRepository.findAllById(List.of(1L, 3L))).willReturn(List.of(forF32, forF33));

        assertThat(provider.resolveFor(GUEST).orElseThrow().attributes()).containsExactlyEntriesOf(Map.of("TER012", "ANSI"));
    }

    @Test
    @DisplayName("U10 — 구운 펌웨어를 선언한 템플릿이 없으면 합치지 않고 실패 사유를 싣는다(굽고 나서 호환을 뺀 경우)")
    void noTemplateDeclaresFlashed_isBlocked() {
        assignedTwoVersions();
        BoardBIOS f34 = BiosMaterialFixtures.approvedFirmware(34L, ms74, "F34");
        flashed(34L, "F34");
        given(biosRepository.findById(34L)).willReturn(Optional.of(f34));
        given(templateRepository.findAllById(List.of(1L, 3L))).willReturn(List.of(forF32, forF33));

        BiosSettingTarget target = provider.resolveFor(GUEST).orElseThrow();

        assertThat(target.isBlocked()).isTrue();
        assertThat(target.isEmpty()).isFalse();   // 건너뜀(NO_TARGET)이 아니라 실패로 간다
        assertThat(target.blockReason()).isEqualTo("메인보드(MS74-HB0)의 BIOS 세팅 템플릿 가운데 구울 BIOS 펌웨어(F34)를 "
                + "기준이나 호환으로 둔 것이 없습니다. 그 펌웨어를 선언한 템플릿을 정의서에 더해야 합니다.");
    }

    @Test
    @DisplayName("U10 — 구운 펌웨어를 두 템플릿이 함께 선언하면 겹침 사유로 실패한다")
    void twoTemplatesDeclareFlashed_isBlocked() {
        assignedTwoVersions();
        forF32.addCompatible(f33);
        flashed(33L, "F33");
        given(biosRepository.findById(33L)).willReturn(Optional.of(f33));
        given(templateRepository.findAllById(List.of(1L, 3L))).willReturn(List.of(forF32, forF33));

        assertThat(provider.resolveFor(GUEST).orElseThrow().blockReason())
                .isEqualTo("템플릿 'MS74 F32' 와 'MS74 F33' 가 구울 BIOS 펌웨어(F33)를 함께 선언해 적용할 템플릿을 정할 수 없습니다.");
    }

    @Test
    @DisplayName("U10 — 구운 펌웨어를 모르면 그 보드 템플릿이 하나일 때만 그 값을 쓴다(지금까지와 같은 결과)")
    void unknownFlashed_singleTemplateStillApplies() {
        SettingAssignmentSnapshot active = snapshot(frozen(template(1L, BOARD, ordered("TER012", "ANSI"))));
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.of(active));
        given(detailRepository.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.of(detail(BOARD)));
        given(templateRepository.findAllById(List.of(1L))).willReturn(List.of(forF32));

        assertThat(provider.resolveFor(GUEST).orElseThrow().attributes()).containsExactlyEntriesOf(Map.of("TER012", "ANSI"));
    }

    @Test
    @DisplayName("구운 펌웨어를 모르는데 그 보드의 템플릿이 둘 이상이면 어느 값을 쓸지 정할 수 없어 실패한다")
    void unknownFlashed_twoTemplates_isBlocked() {
        assignedTwoVersions();
        given(historyRepository.findAllByServerIdOrderByStartedAt(GUEST)).willReturn(List.of());
        given(templateRepository.findAllById(List.of(1L, 3L))).willReturn(List.of(forF32, forF33));

        BiosSettingTarget target = provider.resolveFor(GUEST).orElseThrow();

        assertThat(target.isBlocked()).isTrue();
        assertThat(target.attributes()).isEmpty();
        assertThat(target.blockReason()).isEqualTo(BiosSettingResolutionProviderImpl.FLASHED_UNKNOWN);
    }

    @Test
    @DisplayName("진단 상세(보드)가 없으면 빈 목표 — 어느 보드인지 모르면 아무 키도 쓰지 않는다")
    void noDetail_isEmptyTarget() {
        SettingAssignmentSnapshot active = snapshot(frozen(template(1L, BOARD, Map.of("BootMode", "UEFI"))));
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.of(active));
        given(detailRepository.findByServerIdWithBoardModel(any())).willReturn(Optional.empty());

        Optional<BiosSettingTarget> target = provider.resolveFor(GUEST);

        assertThat(target).isPresent();
        assertThat(target.get().isEmpty()).isTrue();
    }

    // ---- 픽스처 --------------------------------------------------------------

    /** 엔티티는 생성 경로가 길어 mock — 이 테스트가 보는 것은 getProcesses · getFrozenBiosSettings 뿐이다. */
    private static SettingAssignmentSnapshot snapshot(FrozenBiosSettings frozen) {
        AssignedProcessSnapshot process = mock(AssignedProcessSnapshot.class);
        given(process.getFrozenBiosSettings()).willReturn(frozen);
        SettingAssignmentSnapshot snapshot = mock(SettingAssignmentSnapshot.class);
        given(snapshot.getProcesses()).willReturn(List.of(process));
        return snapshot;
    }

    private static FrozenBiosSettings frozen(FrozenBiosTemplate... templates) {
        return new FrozenBiosSettings(Arrays.asList(templates));
    }

    private static FrozenBiosTemplate template(long id, long boardId, Map<String, Object> values) {
        Map<BiosAttributeName, BiosAttributeValue> entries = new LinkedHashMap<>();
        values.forEach((k, v) -> entries.put(BiosAttributeName.of(k), new BiosAttributeValue(v)));
        return new FrozenBiosTemplate(id, boardId, new BiosSettingValues(entries));
    }

    private static Map<String, Object> ordered(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((String) kv[i], kv[i + 1]);
        }
        return map;
    }

    private static GuestServerDetail detail(long boardId) {
        return GuestServerDetail.builder().boardModel(BoardModel.builder().id(boardId).build()).build();
    }
}
