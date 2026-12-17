package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingBoardCardResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateCreateViewResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateCreateViewResponse.NotCarried;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse.Badge;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareSelectResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareSelectResponse.Option;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.dto.response.BiosWidgetRowResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosTemplateFixtures.enumAttr;
import static com.example.serverprovision.support.BiosTemplateFixtures.menu;
import static com.example.serverprovision.support.BiosTemplateFixtures.menuPlacing;
import static com.example.serverprovision.support.BiosTemplateFixtures.resolved;
import static com.example.serverprovision.support.BiosTemplateFixtures.template;
import static com.example.serverprovision.support.BiosTemplateFixtures.values;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 템플릿을 새로 만드는 길의 화면: 메인보드 카드, 기준 펌웨어 선택, 작성과 복제.
 * 정책은 실제 것을 쓴다. 한 메인보드에 F32(승인), F31(승인, 비활성), F29(미검증)가 순위 순으로 있다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosTemplateAuthoringQueryServiceTest {

    @Mock BoardModelRepository boardModelRepository;
    @Mock BiosRepository biosRepository;
    @Mock BiosSettingTemplateRepository templateRepository;
    @Mock BiosRegistryResolver registryResolver;

    private BiosTemplateAuthoringQueryService service;

    private final BoardModel board = board(1L, "MS04-CE0");
    private final BoardBIOS f32 = approvedFirmware(1L, board, "F32");
    private final BoardBIOS f31 = disabledApproved(2L, "F31");
    private final BoardBIOS f29 = firmware(3L, board, "F29");

    private BoardBIOS disabledApproved(long id, String version) {
        BoardBIOS firmware = BoardBIOS.builder().id(id).boardModel(board).name("BIOS " + version).version(version)
                .versionRank((int) id).isEnabled(false).isDeleted(false).build();
        firmware.approve("root", AT);
        return firmware;
    }

    @BeforeEach
    void setUp() {
        service = new BiosTemplateAuthoringQueryService(boardModelRepository, biosRepository, templateRepository,
                registryResolver, new BiosTemplateFirmwarePolicy(registryResolver));
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(1L)).willReturn(List.of(f32, f31, f29));
        given(registryResolver.hasMaterials(any())).willReturn(true);
        for (BoardBIOS firmware : List.of(f32, f31, f29)) {
            given(biosRepository.findByIdAndBoardModel_Id(firmware.getId(), 1L)).willReturn(Optional.of(firmware));
        }
    }

    private void materials(BoardBIOS firmware, BiosSetupMenu menu) {
        given(registryResolver.resolve(firmware)).willReturn(resolved(firmware, menu));
    }

    private static BiosAttribute speedStep(String defaultValue, String... options) {
        return enumAttr("SpeedStep", "SpeedStep", defaultValue, options);
    }

    private static BiosAttribute vtd() {
        return enumAttr("VTd", "Intel VT-d", "Enabled", "Enabled", "Disabled");
    }

    /* ─────────────────────────── 메인보드 카드 ─────────────────────────── */

    @Test
    @DisplayName("메인보드 카드: 기준으로 고를 수 있는 펌웨어가 하나라도 있으면 열리고, 미검증뿐이면 닫힌다")
    void findBoards_flagsBoardsWithSelectableFirmware() {
        BoardModel unverifiedOnly = board(2L, "MD72-HB3");
        BoardModel empty = board(3L, "MS94-FS0");
        given(boardModelRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc())
                .willReturn(List.of(board, unverifiedOnly, empty));
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(2L))
                .willReturn(List.of(firmware(21L, unverifiedOnly, "F42")));
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(3L)).willReturn(List.of());

        List<BiosSettingBoardCardResponse> cards = service.findBoards();

        assertThat(cards).extracting(BiosSettingBoardCardResponse::modelName, BiosSettingBoardCardResponse::catalogAvailable)
                .containsExactly(
                        org.assertj.core.api.Assertions.tuple("MS04-CE0", true),
                        org.assertj.core.api.Assertions.tuple("MD72-HB3", false),
                        org.assertj.core.api.Assertions.tuple("MS94-FS0", false));
    }

    /* ─────────────────────────── 기준 펌웨어 선택 ─────────────────────────── */

    @Test
    @DisplayName("기준 펌웨어 선택: 순위 순으로 내고, 승인된 펌웨어는 비활성이어도 고를 수 있다. 미검증은 사유와 함께 막는다")
    void firmwareOptions_listsRankOrderedWithBlockReasons() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(1L)).willReturn(Optional.of(board));

        BiosTemplateFirmwareSelectResponse select = service.firmwareOptions(1L);

        assertThat(select.copying()).isFalse();
        assertThat(select.boardModelName()).isEqualTo("MS04-CE0");
        assertThat(select.options()).extracting(o -> o.firmware().version(), Option::selectable)
                .containsExactly(
                        org.assertj.core.api.Assertions.tuple("F32", true),
                        org.assertj.core.api.Assertions.tuple("F31", true),
                        org.assertj.core.api.Assertions.tuple("F29", false));
        assertThat(select.options().get(0).firmware().badges()).containsExactly(new Badge("최신", "n-badge-blue"));
        assertThat(select.options().get(1).firmware().badges()).containsExactly(new Badge("비활성", "n-badge-off"));
        assertThat(select.options().get(0).approvedAt()).isEqualTo(AT);
        assertThat(select.options().get(2).approvedAt()).isNull();
        assertThat(select.options()).extracting(Option::blockReason)
                .containsExactly(null, null, "승인되지 않은 펌웨어는 고를 수 없습니다.");
    }

    @Test
    @DisplayName("기준 펌웨어 선택: 없는 메인보드와 휴지통의 메인보드는 404")
    void firmwareOptions_unknownBoard_throws404() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.firmwareOptions(99L)).isInstanceOf(BoardModelNotFoundException.class);
    }

    @Test
    @DisplayName("복제의 기준 펌웨어 선택: 원본과 같은 메인보드의 펌웨어를 내고 원본의 기준 펌웨어를 표시한다")
    void copyFirmwareOptions_marksCurrentBase() {
        given(templateRepository.findById(7L))
                .willReturn(Optional.of(template(7L, "표준", f31, values("SpeedStep", "Disabled"))));

        BiosTemplateFirmwareSelectResponse select = service.copyFirmwareOptions(7L);

        assertThat(select.copying()).isTrue();
        assertThat(select.copy().templateName()).isEqualTo("표준");
        assertThat(select.options()).extracting(o -> o.firmware().version(), Option::currentBase)
                .containsExactly(
                        org.assertj.core.api.Assertions.tuple("F32", false),
                        org.assertj.core.api.Assertions.tuple("F31", true),
                        org.assertj.core.api.Assertions.tuple("F29", false));
    }

    @Test
    @DisplayName("복제의 기준 펌웨어 선택: 없는 템플릿은 404")
    void copyFirmwareOptions_unknownTemplate_throws404() {
        given(templateRepository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.copyFirmwareOptions(99L)).isInstanceOf(BiosSettingTemplateNotFoundException.class);
    }

    /* ─────────────────────────── 작성 ─────────────────────────── */

    @Test
    @DisplayName("작성 화면: 고른 펌웨어의 자료로 연다. 굽기 목표가 아닌 펌웨어를 골라도 그 펌웨어의 자료다")
    void createView_usesChosenFirmware() {
        materials(f31, menu(speedStep("Enabled", "Enabled", "Disabled"), vtd()));

        BiosSettingTemplateCreateViewResponse view = service.createView(1L, f31.getId(), null);

        assertThat(view.baseFirmware().version()).isEqualTo("F31");
        assertThat(view.baseFirmware().badges()).containsExactly(new Badge("비활성", "n-badge-off"));
        assertThat(view.baseOrigin()).isEqualTo("2026-11-30 업로드");
        assertThat(view.boardModelName()).isEqualTo("MS04-CE0");
        assertThat(view.copy()).isNull();
        assertThat(view.bios().pages().get(0).rows()).hasSize(2);
        verify(registryResolver, never()).resolve(f32);
    }

    @Test
    @DisplayName("작성 화면: 다른 메인보드의 펌웨어 주소는 404")
    void createView_firmwareOfOtherBoard_throws404() {
        given(biosRepository.findByIdAndBoardModel_Id(77L, 1L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.createView(1L, 77L, null)).isInstanceOf(BiosNotFoundException.class);
    }

    @Test
    @DisplayName("작성 화면: 미검증 펌웨어의 주소를 직접 열면 404 이고 그 자료를 열지 않는다")
    void createView_unverifiedFirmware_throws404() {
        assertThatThrownBy(() -> service.createView(1L, f29.getId(), null))
                .isInstanceOf(BiosCatalogNotFoundException.class)
                .hasMessage("승인되지 않은 펌웨어는 고를 수 없습니다.");
        verify(registryResolver, never()).resolve(any());
    }

    /* ─────────────────────────── 복제 ─────────────────────────── */

    private void source(BiosSettingTemplate template) {
        given(templateRepository.findById(template.getId())).willReturn(Optional.of(template));
    }

    @Test
    @DisplayName("복제: 새 기준에 맞는 값만 선택 칸에 채우고, 맞지 않는 값은 사유와 함께 알린다. 이름은 '원본 복사본' 이다")
    void createView_copy_carriesFittingValues() {
        source(template(7L, "표준", f31, values("SpeedStep", "Disabled", "VTd", "Disabled")));
        materials(f32, menu(speedStep("Enable", "Enable", "Disable"), vtd()));

        BiosSettingTemplateCreateViewResponse view = service.createView(1L, f32.getId(), 7L);

        assertThat(view.copy().sourceId()).isEqualTo(7L);
        assertThat(view.copy().sourceName()).isEqualTo("표준");
        assertThat(view.copy().name()).isEqualTo("표준 복사본");
        assertThat(view.copy().description()).isEqualTo("설명");
        assertThat(view.copy().carriedCount()).isEqualTo(1);
        assertThat(view.copy().notCarried()).containsExactly(
                new NotCarried("SpeedStep", "SpeedStep", "Disabled(허용 값: Enable, Disable)"));
        List<BiosWidgetRowResponse> rows = view.bios().pages().get(0).rows().stream()
                .map(BiosWidgetRowResponse.class::cast).toList();
        assertThat(rows).extracting(BiosWidgetRowResponse::attributeName, BiosWidgetRowResponse::storedValue)
                .containsExactly(
                        org.assertj.core.api.Assertions.tuple("SpeedStep", null),
                        org.assertj.core.api.Assertions.tuple("VTd", "Disabled"));
    }

    @Test
    @DisplayName("복제: 새 기준에 없는 속성은 화면 이름 없이 알리고, 값은 맞지만 편집 화면에 선택 칸이 없는 속성도 옮기지 못한 것으로 센다")
    void createView_copy_reportsMissingAndUnplaced() {
        source(template(7L, "표준", f31, values("SpeedStep", "Disabled", "VTd", "Disabled", "Gone0001", "X")));
        BiosAttribute speedStep = speedStep("Enabled", "Enabled", "Disabled");
        // VTd 는 속성 JSON 에 있지만 메뉴 XML 에 놓이지 않았다
        materials(f32, menuPlacing(List.of(speedStep), speedStep, vtd()));

        BiosSettingTemplateCreateViewResponse view = service.createView(1L, f32.getId(), 7L);

        assertThat(view.copy().carriedCount()).isEqualTo(1);
        assertThat(view.copy().notCarried()).containsExactly(
                new NotCarried("Gone0001", null, "이 BIOS 에 없는 항목"),
                new NotCarried("VTd", "Intel VT-d", "이 펌웨어의 편집 화면에 없는 항목"));
    }

    @Test
    @DisplayName("복제: '원본 복사본' 이 이미 있으면 번호를 붙인 다음 이름을 제안한다")
    void createView_copy_suggestsNextFreeName() {
        source(template(7L, "표준", f31, values("VTd", "Disabled")));
        materials(f32, menu(vtd()));
        given(templateRepository.existsByName("표준 복사본")).willReturn(true);
        given(templateRepository.existsByName("표준 복사본 2")).willReturn(true);

        assertThat(service.createView(1L, f32.getId(), 7L).copy().name()).isEqualTo("표준 복사본 3");
    }

    @Test
    @DisplayName("복제: 원본과 같은 펌웨어를 기준으로 골라도 된다. 값이 모두 옮겨진다")
    void createView_copy_sameBase() {
        source(template(7L, "표준", f31, values("SpeedStep", "Disabled", "VTd", "Disabled")));
        materials(f31, menu(speedStep("Enabled", "Enabled", "Disabled"), vtd()));

        BiosSettingTemplateCreateViewResponse view = service.createView(1L, f31.getId(), 7L);

        assertThat(view.copy().carriedCount()).isEqualTo(2);
        assertThat(view.copy().notCarried()).isEmpty();
    }

    @Test
    @DisplayName("복제: 다른 메인보드의 템플릿과 없는 템플릿을 원본으로 주면 404")
    void createView_copy_sourceOfOtherBoard_throws404() {
        BoardModel other = board(2L, "MS74-HB0");
        source(template(8L, "다른 보드", approvedFirmware(41L, other, "F33"), values("VTd", "Disabled")));
        materials(f32, menu(vtd()));
        given(templateRepository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.createView(1L, f32.getId(), 8L))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);
        assertThatThrownBy(() -> service.createView(1L, f32.getId(), 99L))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);
    }
}
