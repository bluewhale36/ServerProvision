package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.assignment.entity.AssignedProcessSnapshot;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.assignment.vo.FrozenBiosSettings;
import com.example.serverprovision.provisioning.assignment.vo.FrozenBiosSettings.FrozenBiosTemplate;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosRegistryResolver;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.FirmwareSelectionRequest;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import com.example.serverprovision.provisioning.setting.vo.ProcessPayload;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosTemplateFixtures.enumAttr;
import static com.example.serverprovision.support.BiosTemplateFixtures.menu;
import static com.example.serverprovision.support.BiosTemplateFixtures.resolved;
import static com.example.serverprovision.support.BiosTemplateFixtures.template;
import static com.example.serverprovision.support.BiosTemplateFixtures.values;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 할당과 개시가 같은 순서(펌웨어 업데이트 단계, 구울 수 있는가, 템플릿의 선언, 값)로 판정하고, 때에 따라 문장과
 * '구울 수 없을 때의 처리' 만 갈리는 것을 고정한다. 템플릿과 펌웨어 사이의 판정은 실제 정책 클래스로 돌린다.
 */
class BiosSettingApplicabilityTest {

    private static final long DEFINITION = 7L;
    private static final long BOARD = 5L;
    private static final long TEMPLATE = 1L;
    private static final UUID GUEST = UUID.randomUUID();
    private static final String NOT_DECLARED_F47 =
            "BIOS 세팅 템플릿(표준 BIOS)이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";
    private static final String ANSI_LINE = "Terminal Type TER012 ANSI(허용 값: VT100, VT-UTF8)";

    private final SettingDefinitionRepository definitions = mock(SettingDefinitionRepository.class);
    private final SettingAssignmentSnapshotRepository assignments = mock(SettingAssignmentSnapshotRepository.class);
    private final GuestServerDetailRepository details = mock(GuestServerDetailRepository.class);
    private final BiosSettingTemplateRepository templates = mock(BiosSettingTemplateRepository.class);
    private final BiosRepository firmwares = mock(BiosRepository.class);
    private final FirmwareResolver firmwareResolver = mock(FirmwareResolver.class);
    private final BiosRegistryResolver registryResolver = mock(BiosRegistryResolver.class);
    private final BiosSettingApplicability applicability = new BiosSettingApplicability(definitions, assignments, details,
            templates, firmwares, firmwareResolver, new BiosTemplateFirmwarePolicy(registryResolver));

    private final BoardModel board = board(BOARD, "MS73-HB1");
    private final BoardBIOS f46 = approvedFirmware(3L, board, "F46");
    private final BoardBIOS f47 = approvedFirmware(9L, board, "F47");
    /** F46 에는 ANSI 가 있고 F47 에는 없다. */
    private final BiosAttribute terminalF46 = enumAttr("TER012", "Terminal Type", "VT100", "VT100", "VT-UTF8", "ANSI");
    private final BiosAttribute terminalF47 = enumAttr("TER012", "Terminal Type", "VT100", "VT100", "VT-UTF8");

    @BeforeEach
    void setUp() {
        given(firmwares.findById(3L)).willReturn(Optional.of(f46));
        given(firmwares.findById(9L)).willReturn(Optional.of(f47));
        given(registryResolver.materialsOf(f46)).willReturn(Optional.of(resolved(f46, menu(terminalF46))));
        given(registryResolver.materialsOf(f47)).willReturn(Optional.of(resolved(f47, menu(terminalF47))));
    }

    // ---- 고정물 -------------------------------------------------------------

    private static BasicUpdateRequest firmwareStep() {
        FirmwareSelectionRequest latest = new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null);
        return new BasicUpdateRequest(new BoardModelSelectionRequest(BoardModelSelectionMode.AUTO, null), latest, latest);
    }

    private void definitionOf(AbstractProcessRequest... requests) {
        SettingDefinition definition = SettingDefinition.builder().name("정의서")
                .processes(Arrays.stream(requests).map(request -> new SettingProcess(new ProcessPayload(request))).toList())
                .build();
        given(definitions.findById(DEFINITION)).willReturn(Optional.of(definition));
    }

    private void liveTemplate(BiosSettingTemplate template) {
        given(templates.findAllById(List.of(TEMPLATE))).willReturn(List.of(template));
        given(templates.findById(TEMPLATE)).willReturn(Optional.of(template));
    }

    /** 굽기 해석이 BIOS 를 그 펌웨어로 골랐다. */
    private void flashTarget(BoardBIOS target) {
        given(firmwareResolver.resolve(any(), eq(BOARD))).willReturn(new FirmwareResolution(
                AxisResolution.selected(target.getId(), target.getVersion(), "/firmware/image.RBU"),
                AxisResolution.of(FirmwareAxisReason.NO_CANDIDATE)));
    }

    private void notFlashable(FirmwareAxisReason reason) {
        given(firmwareResolver.resolve(any(), eq(BOARD))).willReturn(new FirmwareResolution(
                AxisResolution.of(reason), AxisResolution.of(FirmwareAxisReason.NO_CANDIDATE)));
    }

    /** 미개시 할당. 펌웨어 업데이트 단계가 있는지와, 복사해 둔 값을 정한다. */
    private SettingAssignmentSnapshot assigned(boolean withFirmwareStep, long frozenBoardId, BiosSettingValues frozenValues) {
        AssignedProcessSnapshot settingProcess = mock(AssignedProcessSnapshot.class);
        given(settingProcess.getFrozenBiosSettings()).willReturn(
                new FrozenBiosSettings(List.of(new FrozenBiosTemplate(TEMPLATE, frozenBoardId, frozenValues))));
        SettingAssignmentSnapshot snapshot = mock(SettingAssignmentSnapshot.class);
        // 메인보드 몫을 고르는 것은 엔티티의 일이라 그 메서드는 실제 것을 돌린다
        org.springframework.test.util.ReflectionTestUtils.setField(snapshot, "processes", List.of(settingProcess));
        given(snapshot.frozenTemplatesFor(any())).willCallRealMethod();
        given(snapshot.processRequestOf(BasicUpdateRequest.class))
                .willReturn(withFirmwareStep ? Optional.of(firmwareStep()) : Optional.empty());
        given(assignments.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.of(snapshot));
        GuestServerDetail detail = mock(GuestServerDetail.class);
        given(detail.getBoardModel()).willReturn(board);
        given(details.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.of(detail));
        return snapshot;
    }

    // ---- 할당 ---------------------------------------------------------------

    @Test
    @DisplayName("할당: 템플릿이 구울 펌웨어를 기준으로 두면 통과한다")
    void assign_baseFirmware_passes() {
        definitionOf(firmwareStep(), new BasicSettingRequest(List.of(TEMPLATE)));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")));
        flashTarget(f46);

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD)).isEmpty();
    }

    @Test
    @DisplayName("할당: 호환으로 둔 펌웨어도 값이 맞으면 통과한다")
    void assign_compatibleFirmware_passes() {
        definitionOf(firmwareStep(), new BasicSettingRequest(List.of(TEMPLATE)));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8"), f47));
        flashTarget(f47);

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD)).isEmpty();
    }

    @Test
    @DisplayName("할당: 값이 맞아도 템플릿이 구울 펌웨어를 기준이나 호환으로 두지 않으면 막는다")
    void assign_notDeclared_blocksEvenWhenValuesFit() {
        definitionOf(firmwareStep(), new BasicSettingRequest(List.of(TEMPLATE)));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8")));
        flashTarget(f47);

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD)).contains(NOT_DECLARED_F47);
        verify(registryResolver, never()).materialsOf(f47);   // 선언이 없으면 값은 대 보지 않는다
    }

    @Test
    @DisplayName("할당(U10): 같은 보드의 템플릿 둘 가운데 구울 펌웨어를 선언한 하나만 대 본다. 다른 버전용 템플릿의 선언 없음은 막지 않는다")
    void assign_twoTemplates_picksDeclaringOne() {
        definitionOf(firmwareStep(), new BasicSettingRequest(List.of(TEMPLATE, 2L)));
        BiosSettingTemplate forF46 = template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI"));
        BiosSettingTemplate forF47 = template(2L, "F47 BIOS", f47, values("TER012", "VT-UTF8"));
        given(templates.findAllById(List.of(TEMPLATE, 2L))).willReturn(List.of(forF46, forF47));
        flashTarget(f47);

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD)).isEmpty();
    }

    @Test
    @DisplayName("할당(U10): 템플릿이 여럿인데 구울 펌웨어를 선언한 것이 없으면 메인보드를 짚어 막는다")
    void assign_twoTemplates_noneDeclares_blocksWithBoard() {
        definitionOf(firmwareStep(), new BasicSettingRequest(List.of(TEMPLATE, 2L)));
        BoardBIOS f45 = approvedFirmware(4L, board, "F45");
        given(templates.findAllById(List.of(TEMPLATE, 2L))).willReturn(List.of(
                template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")),
                template(2L, "옛 BIOS", f45, values("TER012", "ANSI"))));
        flashTarget(f47);

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD)).contains("메인보드(MS73-HB1)의 BIOS 세팅 템플릿 가운데 "
                + "구울 BIOS 펌웨어(F47)를 기준이나 호환으로 둔 것이 없습니다. 그 펌웨어를 선언한 템플릿을 정의서에 더해야 합니다.");
    }

    @Test
    @DisplayName("할당(U10 Q7): 저장 뒤 호환 추가로 두 템플릿이 구울 펌웨어를 함께 선언하면 겹침 사유로 막는다")
    void assign_twoTemplatesDeclareTarget_blocksAsAmbiguous() {
        definitionOf(firmwareStep(), new BasicSettingRequest(List.of(TEMPLATE, 2L)));
        given(templates.findAllById(List.of(TEMPLATE, 2L))).willReturn(List.of(
                template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8"), f47),
                template(2L, "F47 BIOS", f47, values("TER012", "VT-UTF8"))));
        flashTarget(f47);

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD))
                .contains("템플릿 '표준 BIOS' 와 'F47 BIOS' 가 구울 BIOS 펌웨어(F47)를 함께 선언해 적용할 템플릿을 정할 수 없습니다.");
    }

    @Test
    @DisplayName("할당: 호환으로 둔 펌웨어인데 값이 맞지 않으면 화면 이름과 사유를 붙여 막는다")
    void assign_valueMismatch_blocks() {
        definitionOf(firmwareStep(), new BasicSettingRequest(List.of(TEMPLATE)));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI"), f47));
        flashTarget(f47);

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD))
                .contains("BIOS 세팅 템플릿(표준 BIOS)의 값이 구울 BIOS 펌웨어(F47)와 맞지 않습니다: " + ANSI_LINE);
    }

    @Test
    @DisplayName("할당: 구울 펌웨어의 BIOS 자료가 없으면 값을 확인할 수 없다고 막는다")
    void assign_noMaterials_blocks() {
        definitionOf(firmwareStep(), new BasicSettingRequest(List.of(TEMPLATE)));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI"), f47));
        flashTarget(f47);
        given(registryResolver.materialsOf(f47)).willReturn(Optional.empty());

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD))
                .contains("구울 BIOS 펌웨어(F47)의 BIOS 자료가 없어 값을 확인할 수 없습니다.");
    }

    @Test
    @DisplayName("할당: 펌웨어 업데이트 단계가 없는 옛 정의서는 저장 가드와 같은 문장으로 막는다")
    void assign_noFirmwareStep_blocks() {
        definitionOf(new BasicSettingRequest(List.of(TEMPLATE)));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")));

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD))
                .contains("BIOS 설정 단계는 펌웨어 업데이트 단계와 함께 있어야 합니다.");
    }

    @ParameterizedTest
    @EnumSource(FirmwareAxisReason.class)
    @DisplayName("할당: 구울 BIOS 펌웨어가 정해지지 않으면 통과시킨다. 구울 수 없는 것은 개시에서 막는다")
    void assign_notFlashable_passes(FirmwareAxisReason reason) {
        definitionOf(firmwareStep(), new BasicSettingRequest(List.of(TEMPLATE)));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")));
        notFlashable(reason);

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD)).isEmpty();
    }

    @Test
    @DisplayName("할당: 그 메인보드 몫의 템플릿이 없으면 볼 것이 없다. 굽기 해석도 돌리지 않는다")
    void assign_noTemplateForBoard_passes() {
        BoardModel other = board(9L, "MS04-CE0");
        definitionOf(new BasicSettingRequest(List.of(TEMPLATE)));
        liveTemplate(template(TEMPLATE, "다른 보드", approvedFirmware(20L, other, "F31"), values("TER012", "ANSI")));

        assertThat(applicability.assignBlockReason(DEFINITION, BOARD)).isEmpty();
        verify(firmwareResolver, never()).resolve(any(), any());
    }

    @Test
    @DisplayName("할당: 정의서나 서버의 메인보드를 모르면 판정하지 않는다")
    void assign_unknownInputs_pass() {
        assertThat(applicability.assignBlockReason(null, BOARD)).isEmpty();
        assertThat(applicability.assignBlockReason(DEFINITION, null)).isEmpty();
        given(definitions.findById(DEFINITION)).willReturn(Optional.empty());
        assertThat(applicability.assignBlockReason(DEFINITION, BOARD)).isEmpty();
    }

    // ---- 개시 ---------------------------------------------------------------

    @Test
    @DisplayName("개시: 구울 수 있고 지금의 템플릿이 그 펌웨어를 두고 복사해 둔 값이 맞으면 통과한다")
    void start_passes() {
        assigned(true, BOARD, values("TER012", "ANSI"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")));
        flashTarget(f46);

        assertThat(applicability.startBlockReason(GUEST)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(FirmwareAxisReason.class)
    @DisplayName("개시: 구울 BIOS 펌웨어를 쓸 수 없으면 건너뛰지 않고 원인 문장과 함께 막는다")
    void start_notFlashable_blocks(FirmwareAxisReason reason) {
        assigned(true, BOARD, values("TER012", "ANSI"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")));
        notFlashable(reason);

        assertThat(applicability.startBlockReason(GUEST))
                .contains("BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. " + reason.getCause());
    }

    @Test
    @DisplayName("개시: 굽기 해석이 고른 펌웨어가 그 사이 지워졌으면 지정한 펌웨어가 삭제된 것으로 막는다")
    void start_targetGoneAfterResolve_blocks() {
        assigned(true, BOARD, values("TER012", "ANSI"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")));
        flashTarget(f46);
        given(firmwares.findById(3L)).willReturn(Optional.empty());

        assertThat(applicability.startBlockReason(GUEST))
                .contains("BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 정의서가 지정한 펌웨어가 삭제되었습니다.");
    }

    @Test
    @DisplayName("개시: 할당한 뒤 구울 펌웨어가 바뀌어 템플릿이 그 펌웨어를 두지 않으면 막고, 템플릿에 호환으로 추가하면 다시 할당하지 않아도 풀린다")
    void start_notDeclared_blocksUntilTemplateDeclares() {
        assigned(true, BOARD, values("TER012", "VT-UTF8"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8")));
        flashTarget(f47);

        assertThat(applicability.startBlockReason(GUEST)).contains(NOT_DECLARED_F47);

        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8"), f47));
        assertThat(applicability.startBlockReason(GUEST)).isEmpty();
    }

    @Test
    @DisplayName("개시: 지금의 템플릿 값은 맞아도 할당할 때 복사해 둔 값이 맞지 않으면 다시 할당하라고 막는다")
    void start_frozenValueMismatch_blocks() {
        assigned(true, BOARD, values("TER012", "ANSI"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8"), f47));
        flashTarget(f47);

        assertThat(applicability.startBlockReason(GUEST))
                .contains("할당된 BIOS 설정 값이 구울 BIOS 펌웨어(F47)와 맞지 않아 정의서를 다시 할당해야 합니다: " + ANSI_LINE);
    }

    @Test
    @DisplayName("개시: 할당한 뒤 템플릿이 삭제되면 선언을 확인할 수 없어 막는다")
    void start_templateGone_blocks() {
        assigned(true, BOARD, values("TER012", "ANSI"));
        given(templates.findById(TEMPLATE)).willReturn(Optional.empty());
        flashTarget(f46);

        assertThat(applicability.startBlockReason(GUEST))
                .contains("할당된 BIOS 세팅 템플릿이 삭제되어 호환을 확인할 수 없습니다. 정의서를 다시 할당해야 합니다.");
    }

    @Test
    @DisplayName("개시: 펌웨어 업데이트 단계 없이 할당된 옛 할당은 다시 할당하라고 막는다")
    void start_noFirmwareStep_blocks() {
        assigned(false, BOARD, values("TER012", "ANSI"));

        assertThat(applicability.startBlockReason(GUEST)).contains(
                "할당된 정의서에 펌웨어 업데이트 단계가 없어 BIOS 설정을 적용할 수 없습니다. 펌웨어 업데이트 단계가 있는 정의서를 다시 할당해야 합니다.");
    }

    @Test
    @DisplayName("개시: 복사해 둔 값이 다른 메인보드 것뿐이면 볼 것이 없다")
    void start_noFrozenValuesForBoard_passes() {
        assigned(false, 9L, values("TER012", "ANSI"));

        assertThat(applicability.startBlockReason(GUEST)).isEmpty();
    }

    @Test
    @DisplayName("개시: 할당이 없거나, 이미 개시했거나, 서버의 메인보드를 모르면 판정하지 않는다")
    void start_outOfScope_passes() {
        given(assignments.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.empty());
        assertThat(applicability.startBlockReason(GUEST)).isEmpty();

        SettingAssignmentSnapshot consumed = assigned(true, BOARD, values("TER012", "ANSI"));
        given(consumed.isConsumed()).willReturn(true);
        notFlashable(FirmwareAxisReason.FILE_MISSING);
        assertThat(applicability.startBlockReason(GUEST)).isEmpty();

        given(consumed.isConsumed()).willReturn(false);
        given(details.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.empty());
        assertThat(applicability.startBlockReason(GUEST)).isEmpty();
    }

    // ---- 굽기 직전(개시한 뒤) ---------------------------------------------------

    /** 개시한 할당. 굽기 해석이 넘기는 BIOS 쪽 결과로 판정하고 해석을 다시 돌리지 않는다. */
    private SettingAssignmentSnapshot started(BiosSettingValues frozenValues) {
        SettingAssignmentSnapshot snapshot = assigned(true, BOARD, frozenValues);
        given(snapshot.isConsumed()).willReturn(true);
        return snapshot;
    }

    private static AxisResolution selected(BoardBIOS target) {
        return AxisResolution.selected(target.getId(), target.getVersion(), "/firmware/image.RBU");
    }

    @Test
    @DisplayName("굽기 직전: 템플릿이 구울 펌웨어를 기준이나 호환으로 두고 복사해 둔 값이 맞으면 통과한다")
    void flash_fits_passes() {
        SettingAssignmentSnapshot snapshot = started(values("TER012", "ANSI"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")));

        assertThat(applicability.flashBlockReason(snapshot, BOARD, selected(f46))).isEmpty();
        verify(firmwareResolver, never()).resolve(any(), any());   // 넘겨받은 결과를 쓰고 다시 해석하지 않는다
    }

    @ParameterizedTest
    @EnumSource(FirmwareAxisReason.class)
    @DisplayName("굽기 직전: 구울 BIOS 펌웨어를 쓸 수 없으면 건너뜀 사유든 차단 사유든 원인 문장과 함께 막는다")
    void flash_notFlashable_blocks(FirmwareAxisReason reason) {
        SettingAssignmentSnapshot snapshot = started(values("TER012", "ANSI"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")));

        assertThat(applicability.flashBlockReason(snapshot, BOARD, AxisResolution.of(reason)))
                .contains("BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. " + reason.getCause());
    }

    @Test
    @DisplayName("굽기 직전: 개시한 뒤 구울 펌웨어가 바뀌어 템플릿이 그 펌웨어를 두지 않으면 막고, 호환으로 추가하면 풀린다")
    void flash_notDeclared_blocksUntilTemplateDeclares() {
        SettingAssignmentSnapshot snapshot = started(values("TER012", "VT-UTF8"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8")));

        assertThat(applicability.flashBlockReason(snapshot, BOARD, selected(f47))).contains(NOT_DECLARED_F47);

        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8"), f47));
        assertThat(applicability.flashBlockReason(snapshot, BOARD, selected(f47))).isEmpty();
    }

    @Test
    @DisplayName("굽기 직전: 복사해 둔 값이 맞지 않으면 막는다. 개시한 뒤에는 다시 할당할 수 없으므로 그 말을 하지 않는다")
    void flash_frozenValueMismatch_blocksWithoutReassignHint() {
        SettingAssignmentSnapshot snapshot = started(values("TER012", "ANSI"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8"), f47));

        Optional<String> reason = applicability.flashBlockReason(snapshot, BOARD, selected(f47));

        assertThat(reason).contains("할당된 BIOS 설정 값이 구울 BIOS 펌웨어(F47)와 맞지 않습니다: " + ANSI_LINE);
        assertThat(reason.orElseThrow()).doesNotContain("다시 할당");
    }

    @Test
    @DisplayName("굽기 직전: 템플릿이 영구 삭제되면 선언을 확인할 수 없어 막는다. 다시 할당하라는 말은 하지 않는다")
    void flash_templateGone_blocks() {
        SettingAssignmentSnapshot snapshot = started(values("TER012", "ANSI"));
        given(templates.findById(TEMPLATE)).willReturn(Optional.empty());

        assertThat(applicability.flashBlockReason(snapshot, BOARD, selected(f46)))
                .contains("할당된 BIOS 세팅 템플릿이 삭제되어 호환을 확인할 수 없습니다.");
    }

    @Test
    @DisplayName("굽기 직전: 구울 펌웨어의 BIOS 자료가 없거나 읽을 수 없으면 예외를 내지 않고 그 사실로 막는다")
    void flash_materialsAbsentOrUnreadable_blocks() {
        SettingAssignmentSnapshot snapshot = started(values("TER012", "VT-UTF8"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8"), f47));

        given(registryResolver.materialsOf(f47)).willReturn(Optional.empty());
        assertThat(applicability.flashBlockReason(snapshot, BOARD, selected(f47)))
                .contains("구울 BIOS 펌웨어(F47)의 BIOS 자료가 없어 값을 확인할 수 없습니다.");

        given(registryResolver.materialsOf(f47)).willThrow(new BiosResourceLoadException("BIOS 자료 해석 실패"));
        assertThat(applicability.flashBlockReason(snapshot, BOARD, selected(f47)))
                .contains("구울 BIOS 펌웨어(F47)의 BIOS 자료를 읽을 수 없어 값을 확인할 수 없습니다.");
    }

    @Test
    @DisplayName("굽기 직전: 굽기 해석이 고른 펌웨어가 그 사이 지워졌으면 지정한 펌웨어가 삭제된 것으로 막는다")
    void flash_targetGoneAfterResolve_blocks() {
        SettingAssignmentSnapshot snapshot = started(values("TER012", "ANSI"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "ANSI")));
        given(firmwares.findById(3L)).willReturn(Optional.empty());

        assertThat(applicability.flashBlockReason(snapshot, BOARD, selected(f46)))
                .contains("BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 정의서가 지정한 펌웨어가 삭제되었습니다.");
    }

    @Test
    @DisplayName("굽기 직전: 그 메인보드 몫으로 복사해 둔 값이 없으면 BIOS 를 구울 수 없어도 판정하지 않는다")
    void flash_noFrozenValuesForBoard_passes() {
        SettingAssignmentSnapshot snapshot = assigned(true, 9L, values("TER012", "ANSI"));
        given(snapshot.isConsumed()).willReturn(true);

        assertThat(applicability.flashBlockReason(snapshot, BOARD, AxisResolution.of(FirmwareAxisReason.FILE_MISSING)))
                .isEmpty();
    }

    @Test
    @DisplayName("굽기 해석에 얹는 판정: 아직 개시하지 않은 할당이면 개시 판정과 같은 문장을 낸다")
    void flash_unstartedAssignment_usesStartSentences() {
        SettingAssignmentSnapshot snapshot = assigned(true, BOARD, values("TER012", "ANSI"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8"), f47));
        flashTarget(f47);

        Optional<String> onPlan = applicability.flashBlockReason(snapshot, BOARD, selected(f47));

        assertThat(onPlan).contains(
                "할당된 BIOS 설정 값이 구울 BIOS 펌웨어(F47)와 맞지 않아 정의서를 다시 할당해야 합니다: " + ANSI_LINE);
        assertThat(onPlan).isEqualTo(applicability.startBlockReason(GUEST));   // 계획 줄과 개시 버튼이 같은 문장이다
    }

    @Test
    @DisplayName("개시: 구울 펌웨어의 BIOS 자료를 읽을 수 없으면 예외를 내지 않고 그 사실로 막는다")
    void start_unreadableMaterials_blocks() {
        assigned(true, BOARD, values("TER012", "VT-UTF8"));
        liveTemplate(template(TEMPLATE, "표준 BIOS", f46, values("TER012", "VT-UTF8"), f47));
        flashTarget(f47);
        given(registryResolver.materialsOf(f47)).willThrow(new BiosResourceLoadException("BIOS 자료 해석 실패"));

        assertThat(applicability.startBlockReason(GUEST))
                .contains("구울 BIOS 펌웨어(F47)의 BIOS 자료를 읽을 수 없어 값을 확인할 수 없습니다.");
    }
}
