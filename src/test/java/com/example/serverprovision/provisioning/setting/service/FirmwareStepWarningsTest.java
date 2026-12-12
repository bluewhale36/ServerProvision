package com.example.serverprovision.provisioning.setting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bmc.entity.BoardBMC;
import com.example.serverprovision.management.bmc.repository.BmcRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.FirmwareSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.response.ExecutionWarningResponse;
import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosTemplateFixtures.template;
import static com.example.serverprovision.support.BiosTemplateFixtures.values;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 정의서 상세의 펌웨어 쪽 경고. BIOS 설정이 없으면 쓸 펌웨어가 없는 쪽은 '실행 시 생략 가능' 이고,
 * BIOS 설정이 있으면 BIOS 를 구워야 하므로 '실행 불가' 가 되는 것을 고정한다.
 */
class FirmwareStepWarningsTest {

    private static final long BOARD = 6L;
    private static final String NOT_DECLARED =
            "BIOS 세팅 템플릿(표준 BIOS)이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";

    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BmcRepository bmcRepository = mock(BmcRepository.class);
    private final BiosSettingTemplateRepository templateRepository = mock(BiosSettingTemplateRepository.class);
    private final BiosTemplateFirmwarePolicy policy = mock(BiosTemplateFirmwarePolicy.class);
    private final com.example.serverprovision.management.board.repository.BoardModelRepository boardModelRepository =
            mock(com.example.serverprovision.management.board.repository.BoardModelRepository.class);
    private final FirmwareStepWarnings warnings = new FirmwareStepWarnings(biosRepository, bmcRepository, boardModelRepository, templateRepository, policy);

    private final BoardModel board = board(BOARD, "MS73-HB1");
    private final BoardBIOS f47 = approvedFirmware(9L, board, "F47");
    private final BoardBIOS f46 = approvedFirmware(3L, board, "F46");

    @BeforeEach
    void bmcRegistered() {
        BoardBMC bmc = mock(BoardBMC.class);
        given(bmc.isEnabled()).willReturn(true);
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(BOARD)).willReturn(List.of(bmc));
    }

    private void ranked(BoardBIOS... firmwares) {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(BOARD)).willReturn(List.of(firmwares));
    }

    private static FirmwareSelectionRequest latest() {
        return new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null);
    }

    private static BasicUpdateRequest firmwareStep(BoardModelSelectionMode mode, FirmwareSelectionRequest bios) {
        Long boardId = mode == BoardModelSelectionMode.SPECIFIED ? BOARD : null;
        return new BasicUpdateRequest(new BoardModelSelectionRequest(mode, boardId == null ? List.of() : List.of(boardId)), bios, latest());
    }

    private static BasicSettingRequest biosSetting(BoardModelSelectionMode mode, Long... templateIds) {
        Long boardId = mode == BoardModelSelectionMode.SPECIFIED ? BOARD : null;
        return new BasicSettingRequest(new BoardModelSelectionRequest(mode, boardId == null ? List.of() : List.of(boardId)), List.of(templateIds));
    }

    private BiosSettingTemplate savedTemplate() {
        BiosSettingTemplate template = template(1L, "표준 BIOS", f46, values("TER012", "ANSI"));
        given(templateRepository.findAllById(List.of(1L))).willReturn(List.of(template));
        return template;
    }

    // ---- 펌웨어 업데이트만 ----------------------------------------------------

    @Test
    @DisplayName("펌웨어 업데이트만(U10): 보드가 여럿이면 보드마다 보고, 문장의 '이 보드' 를 그 메인보드 이름으로 바꾼다")
    void firmwareOnly_multipleBoards_perBoardSentences() {
        BoardModel ms03 = board(4L, "MS03-CE0");
        given(boardModelRepository.findById(BOARD)).willReturn(Optional.of(board));
        given(boardModelRepository.findById(4L)).willReturn(Optional.of(ms03));
        ranked(f47);
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(4L)).willReturn(List.of());
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(4L)).willReturn(List.of());
        BasicUpdateRequest twoBoards = new BasicUpdateRequest(BoardModelSelectionRequest.specified(BOARD, 4L), latest(), latest());

        assertThat(warnings.of(List.of(twoBoards))).containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE, List.of(
                "메인보드(MS03-CE0)에 승인된 BIOS 펌웨어가 없어 실행 시 BIOS 업데이트를 생략합니다.",
                "메인보드(MS03-CE0)에 등록된 BMC 펌웨어가 없어 실행 시 BMC 업데이트를 생략합니다."), false));
    }

    @Test
    @DisplayName("BIOS 설정(U10): 같은 보드에 템플릿이 둘이면 굽기 목표를 선언한 템플릿만 대 보고, 하나도 없으면 메인보드를 짚는다")
    void biosSetting_twoTemplatesOnBoard_judgedByDeclaringOne() {
        ranked(f47);
        BiosSettingTemplate forF46 = template(1L, "표준 BIOS", f46, values("TER012", "ANSI"));
        BiosSettingTemplate forF47 = template(2L, "F47 BIOS", f47, values("TER012", "VT100"));
        given(templateRepository.findAllById(List.of(1L, 2L))).willReturn(List.of(forF46, forF47));
        given(policy.applyBlockReason(forF47, f47)).willReturn(Optional.empty());
        var request = List.<com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest>of(
                firmwareStep(BoardModelSelectionMode.SPECIFIED, latest()), biosSetting(BoardModelSelectionMode.SPECIFIED, 1L, 2L));

        assertThat(warnings.of(request)).isEmpty();

        given(templateRepository.findAllById(List.of(1L))).willReturn(List.of(forF46));
        given(policy.noneDeclaredReason(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(f47), org.mockito.ArgumentMatchers.eq("MS73-HB1")))
                .willReturn(NOT_DECLARED);
        assertThat(warnings.of(List.of(firmwareStep(BoardModelSelectionMode.SPECIFIED, latest()),
                biosSetting(BoardModelSelectionMode.SPECIFIED, 1L))))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_SETTING, List.of(NOT_DECLARED), true));
    }

    @Test
    @DisplayName("펌웨어 업데이트만: 승인된 BIOS 펌웨어가 없으면 생략 경고다. 미검증 펌웨어가 있어도 같다. 승인된 것이 있으면 경고가 없다")
    void firmwareOnly_noApprovedBios_isSkippable() {
        var request = List.<com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest>of(
                firmwareStep(BoardModelSelectionMode.SPECIFIED, latest()));
        ranked(firmware(8L, board, "F48"));

        assertThat(warnings.of(request)).containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE,
                List.of("이 보드에 승인된 BIOS 펌웨어가 없어 실행 시 BIOS 업데이트를 생략합니다."), false));

        ranked(firmware(8L, board, "F48"), f47);
        assertThat(warnings.of(request)).isEmpty();
    }

    @Test
    @DisplayName("펌웨어 업데이트만: 지정한 BIOS 펌웨어의 승인이 취소됐으면 생략 경고다")
    void firmwareOnly_specifiedUnusable_isSkippable() {
        BoardBIOS unverified = firmware(8L, board, "F48");
        given(biosRepository.findByIdAndBoardModel_Id(8L, BOARD)).willReturn(Optional.of(unverified));

        assertThat(warnings.of(List.of(firmwareStep(BoardModelSelectionMode.SPECIFIED,
                new FirmwareSelectionRequest(FirmwareSelectionMode.SPECIFIED, 8L)))))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE,
                        List.of("지정한 BIOS 펌웨어를 쓸 수 없어 실행 시 BIOS 업데이트를 생략합니다."), false));
    }

    @Test
    @DisplayName("펌웨어 업데이트만: 등록된 BMC 펌웨어가 없으면 생략 경고다")
    void firmwareOnly_noBmc_isSkippable() {
        ranked(f47);
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(BOARD)).willReturn(List.of());

        assertThat(warnings.of(List.of(firmwareStep(BoardModelSelectionMode.SPECIFIED, latest()))))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE,
                        List.of("이 보드에 등록된 BMC 펌웨어가 없어 실행 시 BMC 업데이트를 생략합니다."), false));
    }

    @Test
    @DisplayName("펌웨어 업데이트만: BIOS 와 BMC 가 모두 없으면 생략 경고 하나에 두 사유를 담는다. 화면이 배지를 하나만 그린다")
    void firmwareOnly_bothMissing_oneSkippableWarning() {
        ranked();
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(BOARD)).willReturn(List.of());

        assertThat(warnings.of(List.of(firmwareStep(BoardModelSelectionMode.SPECIFIED, latest()))))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE, List.of(
                        "이 보드에 승인된 BIOS 펌웨어가 없어 실행 시 BIOS 업데이트를 생략합니다.",
                        "이 보드에 등록된 BMC 펌웨어가 없어 실행 시 BMC 업데이트를 생략합니다."), false));
    }

    @Test
    @DisplayName("BIOS 설정이 있으면: BIOS 와 BMC 가 모두 없을 때 개시를 막는 사유와 생략되는 사유를 따로 낸다. 막는 쪽이 앞이다")
    void withBiosSetting_bothMissing_blockingThenSkippable() {
        savedTemplate();
        ranked();
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(BOARD)).willReturn(List.of());

        assertThat(warnings.of(List.of(firmwareStep(BoardModelSelectionMode.SPECIFIED, latest()),
                biosSetting(BoardModelSelectionMode.SPECIFIED, 1L))))
                .containsExactly(
                        new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE,
                                List.of(FirmwareStepWarnings.BIOS_NONE_BLOCKS_START), true),
                        new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE,
                                List.of("이 보드에 등록된 BMC 펌웨어가 없어 실행 시 BMC 업데이트를 생략합니다."), false));
    }

    @Test
    @DisplayName("펌웨어 업데이트만: 보드가 자동 감지면 설계 때 메인보드를 알 수 없어 보지 않는다")
    void firmwareOnly_autoBoard_notJudged() {
        assertThat(warnings.of(List.of(firmwareStep(BoardModelSelectionMode.AUTO, latest())))).isEmpty();
    }

    // ---- BIOS 설정이 함께 있을 때 ----------------------------------------------

    @Test
    @DisplayName("BIOS 설정이 있으면: 승인된 BIOS 펌웨어가 없는 것은 생략이 아니라 실행 불가다. 폼과 같은 문장이다")
    void withBiosSetting_noApprovedBios_blocks() {
        savedTemplate();
        ranked();

        assertThat(warnings.of(List.of(firmwareStep(BoardModelSelectionMode.SPECIFIED, latest()),
                biosSetting(BoardModelSelectionMode.SPECIFIED, 1L))))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE,
                        List.of(FirmwareStepWarnings.BIOS_NONE_BLOCKS_START), true));
        assertThat(FirmwareStepWarnings.BIOS_NONE_BLOCKS_START)
                .isEqualTo("이 보드에 승인되고 활성인 BIOS 펌웨어가 없습니다. BIOS 설정 단계가 있어 개시할 수 없습니다.");
    }

    @Test
    @DisplayName("BIOS 설정이 있으면: 승인된 펌웨어가 비활성뿐이어도 실행 불가다. 그래서 문장이 승인과 활성을 함께 말한다")
    void withBiosSetting_approvedButDisabled_blocks() {
        savedTemplate();
        BoardBIOS disabledApproved = BoardBIOS.builder().id(8L).boardModel(board).name("BIOS F48").version("F48")
                .versionRank(1).isEnabled(false).isDeleted(false).build();
        disabledApproved.approve("root", java.time.LocalDateTime.of(2026, 12, 3, 10, 0));
        ranked(disabledApproved);

        assertThat(warnings.of(List.of(firmwareStep(BoardModelSelectionMode.SPECIFIED, latest()),
                biosSetting(BoardModelSelectionMode.SPECIFIED, 1L))))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE,
                        List.of("이 보드에 승인되고 활성인 BIOS 펌웨어가 없습니다. BIOS 설정 단계가 있어 개시할 수 없습니다."), true));
    }

    @Test
    @DisplayName("BIOS 설정이 있으면: 지정한 BIOS 펌웨어를 쓸 수 없는 것도 실행 불가다")
    void withBiosSetting_specifiedUnusable_blocks() {
        savedTemplate();
        given(biosRepository.findByIdAndBoardModel_Id(8L, BOARD)).willReturn(Optional.of(firmware(8L, board, "F48")));

        assertThat(warnings.of(List.of(
                firmwareStep(BoardModelSelectionMode.SPECIFIED, new FirmwareSelectionRequest(FirmwareSelectionMode.SPECIFIED, 8L)),
                biosSetting(BoardModelSelectionMode.SPECIFIED, 1L))))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE,
                        List.of("지정한 BIOS 펌웨어를 쓸 수 없습니다. BIOS 설정 단계가 있어 개시할 수 없습니다."), true));
    }

    @Test
    @DisplayName("BIOS 설정이 있으면: 템플릿을 구울 BIOS 펌웨어에 적용할 수 없으면 BIOS 설정 쪽에 실행 불가로 낸다. 문장은 할당 판정과 같은 정책이 낸다")
    void withBiosSetting_templateNotApplicable_blocks() {
        BiosSettingTemplate template = savedTemplate();
        ranked(f47, f46);
        // 템플릿 하나가 굽기 목표(F47)를 선언하지 않는다. 템플릿이 하나면 정책이 그 템플릿을 짚는 문장을 낸다(U10).
        given(policy.noneDeclaredReason(org.mockito.ArgumentMatchers.argThat(choice -> choice.candidates().contains(template)),
                org.mockito.ArgumentMatchers.eq(f47), org.mockito.ArgumentMatchers.eq("MS73-HB1"))).willReturn(NOT_DECLARED);

        assertThat(warnings.of(List.of(firmwareStep(BoardModelSelectionMode.SPECIFIED, latest()),
                biosSetting(BoardModelSelectionMode.SPECIFIED, 1L))))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_SETTING, List.of(NOT_DECLARED), true));
    }

    @Test
    @DisplayName("BIOS 설정이 있으면: 지정한 BIOS 펌웨어가 구울 펌웨어다. 템플릿을 그 펌웨어에 대 본다")
    void withBiosSetting_specifiedFirmwareIsTheTarget() {
        BiosSettingTemplate template = savedTemplate();
        given(biosRepository.findByIdAndBoardModel_Id(3L, BOARD)).willReturn(Optional.of(f46));
        given(policy.applyBlockReason(template, f46)).willReturn(Optional.empty());

        assertThat(warnings.of(List.of(
                firmwareStep(BoardModelSelectionMode.SPECIFIED, new FirmwareSelectionRequest(FirmwareSelectionMode.SPECIFIED, 3L)),
                biosSetting(BoardModelSelectionMode.SPECIFIED, 1L)))).isEmpty();
    }

    @Test
    @DisplayName("BIOS 설정이 있으면: 보드가 자동 감지여도 템플릿의 메인보드마다 굽기 목표와 대 본다. 승인된 펌웨어가 없으면 그 메인보드 이름으로 알린다")
    void withBiosSetting_autoBoard_judgesPerTemplateBoard() {
        BiosSettingTemplate template = savedTemplate();
        ranked(f47);
        given(policy.noneDeclaredReason(org.mockito.ArgumentMatchers.argThat(choice -> choice.candidates().contains(template)),
                org.mockito.ArgumentMatchers.eq(f47), org.mockito.ArgumentMatchers.eq("MS73-HB1"))).willReturn(NOT_DECLARED);

        var request = List.<com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest>of(
                firmwareStep(BoardModelSelectionMode.AUTO, latest()), biosSetting(BoardModelSelectionMode.AUTO, 1L));
        assertThat(warnings.of(request))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_SETTING, List.of(NOT_DECLARED), true));

        ranked();
        assertThat(warnings.of(request)).containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_SETTING,
                List.of("메인보드(MS73-HB1)에 승인되고 활성인 BIOS 펌웨어가 없습니다. BIOS 설정 단계가 있어 이 메인보드의 서버를 개시할 수 없습니다."),
                true));
    }

    @Test
    @DisplayName("옛 정의서: BIOS 설정만 있고 펌웨어 업데이트가 없으면 저장 가드와 같은 문장으로 실행 불가다")
    void biosSettingWithoutFirmwareStep_blocks() {
        assertThat(warnings.of(List.of(biosSetting(BoardModelSelectionMode.AUTO, 1L))))
                .containsExactly(new ExecutionWarningResponse(SettingProcessType.BASIC_SETTING,
                        List.of("BIOS 설정 단계는 펌웨어 업데이트 단계와 함께 있어야 합니다."), true));
    }
}
