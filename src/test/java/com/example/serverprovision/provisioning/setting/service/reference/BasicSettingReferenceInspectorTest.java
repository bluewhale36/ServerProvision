package com.example.serverprovision.provisioning.setting.service.reference;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosRegistryResolver;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.FirmwareSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import com.example.serverprovision.provisioning.setting.exception.DisabledResourceReferenceException;
import com.example.serverprovision.provisioning.setting.exception.InvalidBiosTemplateSelectionException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * U2-2-3 CP4 — BASIC_SETTING 검사기: 자체 보드 selector(2026-07-07 개정) 기준의
 * 보드 가드 + 템플릿 실존/보드 중복/보드 일치 규칙.
 */
@ExtendWith(MockitoExtension.class)
class BasicSettingReferenceInspectorTest {

    private static final ProcessValidationContext CTX = new ProcessValidationContext(List.of());

    @Mock BiosSettingTemplateRepository repository;
    @Mock BoardModelRepository boardModelRepository;
    @Mock BiosRepository biosRepository;
    BasicSettingReferenceInspector inspector;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        inspector = new BasicSettingReferenceInspector(
                repository, new ChosenBoardReader(boardModelRepository, new BoardSelectionPolicy()),
                boardModelRepository, biosRepository,
                new BiosTemplateFirmwarePolicy(Mockito.mock(BiosRegistryResolver.class)));
    }

    private BiosSettingTemplate template(Long boardId, String boardName) {
        BiosSettingTemplate template = Mockito.mock(BiosSettingTemplate.class);
        BoardModel board = Mockito.mock(BoardModel.class);
        Mockito.lenient().when(board.getId()).thenReturn(boardId);
        Mockito.lenient().when(board.getModelName()).thenReturn(boardName);
        Mockito.lenient().when(template.getBoardModel()).thenReturn(board);
        return template;
    }

    private static BasicSettingRequest auto(List<Long> ids) {
        return new BasicSettingRequest(ids); // 편의 생성자 = AUTO
    }

    private static BasicSettingRequest specified(Long boardId, List<Long> ids) {
        return new BasicSettingRequest(
                BoardModelSelectionRequest.specified(boardId), ids);
    }

    /** 그 펌웨어들을 기준이나 호환으로 두는 템플릿. */
    private BiosSettingTemplate declaring(Long boardId, String name, Long... firmwareIds) {
        BiosSettingTemplate template = template(boardId, "MS74-HB0");
        Set<Long> ids = new LinkedHashSet<>(List.of(firmwareIds));
        Mockito.lenient().when(template.getName()).thenReturn(name);
        Mockito.lenient().when(template.declaredFirmwareIds()).thenReturn(ids);
        Mockito.lenient().when(template.declares(Mockito.anyLong())).thenAnswer(call -> ids.contains((Long) call.getArgument(0)));
        return template;
    }

    private static BasicSettingRequest specifiedBoards(List<Long> boardIds, List<Long> ids) {
        return new BasicSettingRequest(new BoardModelSelectionRequest(BoardModelSelectionMode.SPECIFIED, boardIds), ids);
    }

    private void stubEnabledBoard(Long boardId) {
        BoardModel board = Mockito.mock(BoardModel.class);
        Mockito.lenient().when(board.getModelName()).thenReturn(boardId == 3L ? "MS03-CE0" : "MS74-HB0");
        given(board.isEnabled()).willReturn(true);
        given(boardModelRepository.findByIdAndIsDeletedFalse(boardId)).willReturn(Optional.of(board));
    }

    @Test
    @DisplayName("자체 보드 selector — SPECIFIED 부존재 404 · disabled 409(field=boardModel)")
    void ownBoardGuard() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(99L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> inspector.validateReferences(specified(99L, List.of(1L)), CTX))
                .isInstanceOf(com.example.serverprovision.management.board.exception.BoardModelNotFoundException.class);

        BoardModel disabled = Mockito.mock(BoardModel.class);
        given(disabled.isEnabled()).willReturn(false);
        Mockito.lenient().when(disabled.getModelName()).thenReturn("MS73-HB1");
        given(boardModelRepository.findByIdAndIsDeletedFalse(6L)).willReturn(Optional.of(disabled));
        assertThatThrownBy(() -> inspector.validateReferences(specified(6L, List.of(1L)), CTX))
                .isInstanceOf(DisabledResourceReferenceException.class)
                .hasFieldOrPropertyWithValue("fieldName", "boardModel");
    }

    @Test
    @DisplayName("템플릿 실존 — 없는 id → 404")
    void unknownTemplate_throws404() {
        given(repository.findById(99L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> inspector.validateReferences(auto(List.of(99L)), CTX))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);
    }

    @Test
    @DisplayName("U10 Q5 — 같은 보드의 템플릿 둘: 선언 펌웨어가 겹치지 않으면 통과, 겹치면 400 + 두 이름과 버전")
    void sameBoardTemplates_overlapRejected() {
        stubEnabledBoard(6L);
        BiosSettingTemplate forF32 = declaring(6L, "MS74 F32", 31L, 32L);
        BiosSettingTemplate forF33 = declaring(6L, "MS74 F33", 33L);
        BiosSettingTemplate overlapping = declaring(6L, "MS74 F32+F33", 32L, 33L);
        given(repository.findById(1L)).willReturn(Optional.of(forF32));
        given(repository.findById(2L)).willReturn(Optional.of(forF33));
        assertThatCode(() -> inspector.validateReferences(specified(6L, List.of(1L, 2L)), CTX))
                .doesNotThrowAnyException();

        given(repository.findById(3L)).willReturn(Optional.of(overlapping));
        BoardBIOS f33 = Mockito.mock(BoardBIOS.class);
        given(f33.getVersion()).willReturn("F33");
        given(biosRepository.findById(33L)).willReturn(Optional.of(f33));
        assertThatThrownBy(() -> inspector.validateReferences(specified(6L, List.of(3L, 2L)), CTX))
                .isInstanceOf(InvalidBiosTemplateSelectionException.class)
                .hasFieldOrPropertyWithValue("fieldName", "biosSettingTemplateIds")
                .hasMessage("같은 메인보드의 템플릿 'MS74 F32+F33' 와 'MS74 F33' 가 같은 BIOS 펌웨어(F33)를 기준이나 호환으로 두고 있습니다.");
    }

    @Test
    @DisplayName("U10 Q5 — 고른 보드 둘에 보드마다 템플릿이 있으면 통과, 템플릿이 빠진 보드가 있으면 400 + 그 보드 이름")
    void everyChosenBoardNeedsTemplate() {
        stubEnabledBoard(6L);
        stubEnabledBoard(3L);
        BiosSettingTemplate ms74 = declaring(6L, "MS74 F33", 33L);
        BiosSettingTemplate ms03 = declaring(3L, "MS03 F12", 12L);
        given(repository.findById(1L)).willReturn(Optional.of(ms74));
        given(repository.findById(5L)).willReturn(Optional.of(ms03));
        assertThatCode(() -> inspector.validateReferences(specifiedBoards(List.of(6L, 3L), List.of(1L, 5L)), CTX))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> inspector.validateReferences(specifiedBoards(List.of(6L, 3L), List.of(1L)), CTX))
                .isInstanceOf(InvalidBiosTemplateSelectionException.class)
                .hasMessage("고른 메인보드마다 BIOS 세팅 템플릿을 하나 이상 골라야 합니다. (빠진 메인보드: MS03-CE0)");

        // 빠진 보드가 여럿이면 고른 순서로 모두 적는다(CP5 F-4, 폼과 같은 문장)
        stubEnabledBoard(9L);
        assertThatThrownBy(() -> inspector.validateReferences(specifiedBoards(List.of(3L, 6L, 9L), List.of(1L)), CTX))
                .hasMessage("고른 메인보드마다 BIOS 세팅 템플릿을 하나 이상 골라야 합니다. (빠진 메인보드: MS03-CE0, MS74-HB0)");
    }

    @Test
    @DisplayName("SPECIFIED — 자체 selector 의 보드와 다른 보드의 템플릿 → 400 · 일치 통과")
    void specifiedMode_boardMatch() {
        stubEnabledBoard(6L);
        BiosSettingTemplate md72 = template(8L, "MD72-HB3");
        given(repository.findById(2L)).willReturn(Optional.of(md72));
        assertThatThrownBy(() -> inspector.validateReferences(specified(6L, List.of(2L)), CTX))
                .isInstanceOf(InvalidBiosTemplateSelectionException.class);

        BiosSettingTemplate ms73 = template(6L, "MS73-HB1");
        given(repository.findById(1L)).willReturn(Optional.of(ms73));
        assertThatCode(() -> inspector.validateReferences(specified(6L, List.of(1L)), CTX))
                .doesNotThrowAnyException();
    }

    /** 펌웨어 업데이트 단계가 그 보드들에 BIOS 를 지정(또는 최신)한 문맥. */
    private static ProcessValidationContext firmwareStep(List<Long> boardIds, Long pinnedBiosId) {
        FirmwareSelectionRequest bios = pinnedBiosId == null
                ? new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null)
                : new FirmwareSelectionRequest(FirmwareSelectionMode.SPECIFIED, pinnedBiosId);
        BasicUpdateRequest update = new BasicUpdateRequest(
                new BoardModelSelectionRequest(BoardModelSelectionMode.SPECIFIED, boardIds),
                bios, new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null));
        return new ProcessValidationContext(List.of(update));
    }

    @Test
    @DisplayName("U12 — 보드 하나에 BIOS 를 지정했으면 그 버전을 선언하지 않은 템플릿은 400 + 템플릿 이름과 지정 버전")
    void pinnedBios_undeclaredTemplateRejected() {
        stubEnabledBoard(6L);
        BiosSettingTemplate forF32 = declaring(6L, "MS74 F32", 32L);
        given(repository.findById(1L)).willReturn(Optional.of(forF32));
        BoardBIOS f33 = Mockito.mock(BoardBIOS.class);
        given(f33.getId()).willReturn(33L);
        given(f33.getVersion()).willReturn("F33");
        given(biosRepository.findById(33L)).willReturn(Optional.of(f33));

        assertThatThrownBy(() -> inspector.validateReferences(specified(6L, List.of(1L)), firmwareStep(List.of(6L), 33L)))
                .isInstanceOf(InvalidBiosTemplateSelectionException.class)
                .hasFieldOrPropertyWithValue("fieldName", "biosSettingTemplateIds")
                .hasMessage("BIOS 세팅 템플릿(MS74 F32): 지정한 BIOS 펌웨어(F33)를 기준이나 호환으로 두지 않은 템플릿입니다.");
    }

    @Test
    @DisplayName("U12 — 지정 버전을 선언한 템플릿은 통과")
    void pinnedBios_declaredTemplatePasses() {
        stubEnabledBoard(6L);
        BiosSettingTemplate both = declaring(6L, "MS74 F32+F33", 32L, 33L);
        given(repository.findById(1L)).willReturn(Optional.of(both));
        BoardBIOS f33 = Mockito.mock(BoardBIOS.class);
        given(f33.getId()).willReturn(33L);
        given(biosRepository.findById(33L)).willReturn(Optional.of(f33));

        assertThatCode(() -> inspector.validateReferences(specified(6L, List.of(1L)), firmwareStep(List.of(6L), 33L)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("U12 — '최신 버전' 정의서는 선언 여부로 막지 않는다(S25-3 D5, U10 A9)")
    void latestBios_notBlockedByDeclaration() {
        stubEnabledBoard(6L);
        BiosSettingTemplate forF32 = declaring(6L, "MS74 F32", 32L);
        given(repository.findById(1L)).willReturn(Optional.of(forF32));

        assertThatCode(() -> inspector.validateReferences(specified(6L, List.of(1L)), firmwareStep(List.of(6L), null)))
                .doesNotThrowAnyException();
    }
}
