package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.dto.request.BiosTemplateCompatibilityRequest;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse.Difference;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse.Mismatch;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse.Row;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse.Badge;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.exception.InvalidBiosValueException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosTemplateFixtures.enumAttr;
import static com.example.serverprovision.support.BiosTemplateFixtures.menu;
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
 * 수정 화면의 판정 미리 보기. plan 의 미리 보기와 같은 데이터로 본다.
 * 기준은 F30 이고, F31 은 Boot Mode 가 UEFI 하나이고 Quiet Boot 의 기본값이 다르며 Patrol Scrub 이 더 있다.
 * F32 는 SpeedStep 과 Turbo Mode 의 값 표기가 다르고, F29 는 미검증이다. 굽기 목표(최신)는 F32 다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosTemplateCompatibilityQueryServiceTest {

    private static final String F31_MISMATCH =
            "호환 펌웨어(F31)와 맞지 않는 값이 있습니다. 값을 되돌리거나 그 펌웨어를 호환에서 제거해야 합니다.";

    @Mock BiosSettingTemplateRepository repository;
    @Mock BiosRepository biosRepository;
    @Mock BiosRegistryResolver registryResolver;

    private BiosTemplateCompatibilityQueryService service;

    private final BoardModel board = board(1L, "MS04-CE0");
    private final BoardBIOS f32 = approvedFirmware(1L, board, "F32");
    private final BoardBIOS f31 = approvedFirmware(2L, board, "F31");
    private final BoardBIOS f30 = approvedFirmware(3L, board, "F30");
    private final BoardBIOS f29 = firmware(4L, board, "F29");

    @BeforeEach
    void setUp() {
        service = new BiosTemplateCompatibilityQueryService(repository, biosRepository, registryResolver,
                new BiosTemplateFirmwarePolicy(registryResolver), new BiosTemplateValueCoercer());
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(1L))
                .willReturn(List.of(f32, f31, f30, f29));
        given(registryResolver.hasMaterials(any())).willReturn(true);
        materials(f30, menu(
                speedStep("Enabled", "Enabled", "Disabled"), turbo("Enabled", "Enabled", "Disabled"), vtd(),
                bootMode("UEFI", "Legacy"), quietBoot("Enabled")));
        materials(f31, menu(
                speedStep("Enabled", "Enabled", "Disabled"), turbo("Enabled", "Enabled", "Disabled"), vtd(),
                bootMode("UEFI"), quietBoot("Disabled"),
                enumAttr("PatrolScrub", "Patrol Scrub", "Disabled", "Enabled", "Disabled")));
        materials(f32, menu(
                speedStep("Enable", "Enable", "Disable"), turbo("Enable", "Enable", "Disable"), vtd(),
                bootMode("UEFI", "Legacy"), quietBoot("Enabled"),
                enumAttr("PatrolScrub", "Patrol Scrub", "Disabled", "Enabled", "Disabled")));
    }

    private static BiosAttribute speedStep(String defaultValue, String... options) {
        return enumAttr("SpeedStep", "SpeedStep", defaultValue, options);
    }

    private static BiosAttribute turbo(String defaultValue, String... options) {
        return enumAttr("TurboMode", "Turbo Mode", defaultValue, options);
    }

    private static BiosAttribute vtd() {
        return enumAttr("VTd", "Intel VT-d", "Enabled", "Enabled", "Disabled");
    }

    private static BiosAttribute bootMode(String... options) {
        return enumAttr("BootMode", "Boot Mode", "UEFI", options);
    }

    private static BiosAttribute quietBoot(String defaultValue) {
        return enumAttr("QuietBoot", "Quiet Boot", defaultValue, "Enabled", "Disabled");
    }

    private void materials(BoardBIOS firmware, BiosSetupMenu menu) {
        given(registryResolver.resolve(firmware)).willReturn(resolved(firmware, menu));
    }

    /** 기준 F30 에 SpeedStep 과 Intel VT-d 를 끈 템플릿. */
    private BiosSettingTemplate saved(BoardBIOS... compatible) {
        BiosSettingTemplate template = template(1L, "표준", f30,
                values("SpeedStep", "Disabled", "VTd", "Disabled"), compatible);
        given(repository.findById(1L)).willReturn(Optional.of(template));
        return template;
    }

    private static final Map<String, String> SAVED_VALUES = Map.of("SpeedStep", "Disabled", "VTd", "Disabled");

    private BiosTemplateCompatibilityResponse preview(Map<String, String> attributes, Long... listed) {
        return service.preview(1L, new BiosTemplateCompatibilityRequest(attributes, List.of(listed)));
    }

    private static Row row(BiosTemplateCompatibilityResponse response, String version) {
        return response.firmwares().stream().filter(r -> r.firmware().version().equals(version)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("표에는 그 메인보드의 다른 펌웨어가 순위 순으로 오른다. 기준은 빠지고 굽기 목표에는 '최신' 이 붙는다")
    void rowsAreOtherFirmwaresInRankOrder() {
        saved();

        BiosTemplateCompatibilityResponse response = preview(SAVED_VALUES);

        assertThat(response.firmwares()).extracting(r -> r.firmware().version()).containsExactly("F32", "F31", "F29");
        assertThat(row(response, "F32").firmware().badges()).containsExactly(new Badge("최신", "n-badge-blue"));
        assertThat(row(response, "F29").firmware().badges()).containsExactly(new Badge("미검증", "n-badge-gray"));
        assertThat(response.saveBlockReasons()).isEmpty();
    }

    @Test
    @DisplayName("값이 맞는 펌웨어는 추가할 수 있다. 목록에 넣으면 저장을 막는 사유가 없다")
    void fittingFirmware_canBeAdded() {
        saved();

        Row notListed = row(preview(SAVED_VALUES), "F31");
        BiosTemplateCompatibilityResponse afterAdd = preview(SAVED_VALUES, f31.getId());

        assertThat(notListed.listed()).isFalse();
        assertThat(notListed.judged()).isTrue();
        assertThat(notListed.mismatches()).isEmpty();
        assertThat(notListed.addBlockReason()).isNull();
        assertThat(row(afterAdd, "F31").listed()).isTrue();
        assertThat(afterAdd.saveBlockReasons()).isEmpty();
    }

    @Test
    @DisplayName("값이 맞지 않는 펌웨어는 추가할 수 없고, 무엇이 맞지 않는지 화면 이름과 사유로 낸다")
    void mismatchedFirmware_cannotBeAdded() {
        saved();

        Row f32Row = row(preview(SAVED_VALUES), "F32");

        assertThat(f32Row.mismatches()).containsExactly(
                new Mismatch("SpeedStep", "SpeedStep", "Disabled(허용 값: Enable, Disable)"));
        assertThat(f32Row.addBlockReason()).isEqualTo("값이 맞지 않는 펌웨어는 호환으로 추가할 수 없습니다.");
    }

    @Test
    @DisplayName("값을 고쳐 호환 펌웨어와 어긋나면 저장을 막는 사유가 생긴다. 그 펌웨어를 빼면 사라진다")
    void changedValueBreaksListedFirmware() {
        saved(f31);
        Map<String, String> withLegacy = Map.of("SpeedStep", "Disabled", "VTd", "Disabled", "BootMode", "Legacy");

        BiosTemplateCompatibilityResponse broken = preview(withLegacy, f31.getId());
        BiosTemplateCompatibilityResponse afterRemove = preview(withLegacy);

        assertThat(row(broken, "F31").mismatches()).containsExactly(
                new Mismatch("BootMode", "Boot Mode", "Legacy(허용 값: UEFI)"));
        assertThat(broken.saveBlockReasons()).containsExactly(F31_MISMATCH);
        // 목록에 남아 있는 동안에는 추가 사유를 내지 않는다. 화면은 [제거] 를 보인다
        assertThat(row(broken, "F31").addBlockReason()).isNull();
        assertThat(afterRemove.saveBlockReasons()).isEmpty();
        assertThat(row(afterRemove, "F31").addBlockReason()).isEqualTo("값이 맞지 않는 펌웨어는 호환으로 추가할 수 없습니다.");
    }

    @Test
    @DisplayName("차이는 템플릿이 바꾸지 않은 속성만 낸다. F31 은 허용 값, 기본값, 이 펌웨어에만 있는 항목 3 건이다")
    void differencesOfUntouchedAttributes() {
        saved();

        Row f31Row = row(preview(SAVED_VALUES), "F31");

        assertThat(f31Row.differences()).containsExactly(
                new Difference("허용 값 차이", "BootMode", "Boot Mode", "UEFI, Legacy", "UEFI"),
                new Difference("기본값 차이", "QuietBoot", "Quiet Boot", "Enabled", "Disabled"),
                new Difference("이 펌웨어에만 있는 항목", "PatrolScrub", "Patrol Scrub", null, null));
        assertThat(f31Row.firmwareOnlyItems()).isTrue();
    }

    @Test
    @DisplayName("미검증 펌웨어는 그 자료로 대 보지 않는다. 판정도 차이도 없고 추가할 수 없다")
    void unverifiedFirmware_isNotJudged() {
        saved();

        Row f29Row = row(preview(SAVED_VALUES), "F29");

        assertThat(f29Row.judged()).isFalse();
        assertThat(f29Row.mismatches()).isEmpty();
        assertThat(f29Row.differences()).isEmpty();
        assertThat(f29Row.addBlockReason()).isEqualTo("승인되지 않은 펌웨어는 고를 수 없습니다.");
        verify(registryResolver, never()).resolve(f29);
    }

    @Test
    @DisplayName("호환으로 둔 펌웨어의 승인이 취소되면 목록에 남고 저장을 막지 않는다. 뺀 뒤에는 다시 추가할 수 없다")
    void revokedCompatible_staysWithoutBlockingSave() {
        saved(f31);
        f31.revokeApproval("root", AT);

        BiosTemplateCompatibilityResponse stillListed = preview(SAVED_VALUES, f31.getId());
        BiosTemplateCompatibilityResponse afterRemove = preview(SAVED_VALUES);

        assertThat(row(stillListed, "F31").listed()).isTrue();
        assertThat(row(stillListed, "F31").judged()).isFalse();
        assertThat(row(stillListed, "F31").addBlockReason()).isNull();
        assertThat(row(stillListed, "F31").firmware().badges()).containsExactly(new Badge("미검증", "n-badge-gray"));
        assertThat(stillListed.saveBlockReasons()).isEmpty();
        assertThat(row(afterRemove, "F31").addBlockReason()).isEqualTo("승인되지 않은 펌웨어는 고를 수 없습니다.");
    }

    @Test
    @DisplayName("호환으로 둔 펌웨어가 휴지통에 가도 표에 남는다. 삭제 표지가 붙고 대 보지 않는다")
    void trashedCompatible_staysInTable() {
        BoardBIOS trashed = BoardBIOS.builder().id(9L).boardModel(board).name("BIOS F28").version("F28")
                .versionRank(5).isEnabled(true).isDeleted(false).build();
        trashed.approve("root", AT);
        saved(trashed);
        trashed.softDelete();

        BiosTemplateCompatibilityResponse response = preview(SAVED_VALUES, 9L);

        assertThat(response.firmwares()).extracting(r -> r.firmware().version()).containsExactly("F32", "F31", "F29", "F28");
        assertThat(row(response, "F28").firmware().badges()).containsExactly(new Badge("삭제", "n-badge-gray"));
        assertThat(row(response, "F28").judged()).isFalse();
        assertThat(row(response, "F28").listed()).isTrue();
        assertThat(response.saveBlockReasons()).isEmpty();
    }

    @Test
    @DisplayName("값을 하나도 고르지 않았어도 판정을 낸다. 불일치는 없고 차이는 속성 전체에서 본다")
    void emptyAttributes_stillJudges() {
        saved();

        Row f32Row = row(preview(Map.of()), "F32");

        assertThat(f32Row.judged()).isTrue();
        assertThat(f32Row.mismatches()).isEmpty();
        assertThat(f32Row.differences()).extracting(Difference::attributeName)
                .containsExactly("SpeedStep", "SpeedStep", "TurboMode", "TurboMode", "PatrolScrub");
    }

    @Test
    @DisplayName("기준 펌웨어의 허용 값이 아닌 값은 저장과 같은 400 이다")
    void invalidAgainstBase_throws400() {
        saved();

        assertThatThrownBy(() -> preview(Map.of("SpeedStep", "Disable")))
                .isInstanceOf(InvalidBiosValueException.class);
    }

    @Test
    @DisplayName("없는 템플릿은 404, 기준 펌웨어를 쓸 수 없게 된 템플릿도 404 다")
    void notFound() {
        given(repository.findById(99L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.preview(99L, new BiosTemplateCompatibilityRequest(Map.of(), List.of())))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);

        saved();
        f30.revokeApproval("root", AT);
        assertThatThrownBy(() -> preview(SAVED_VALUES))
                .isInstanceOf(BiosCatalogNotFoundException.class)
                .hasMessageContaining("기준 펌웨어가 승인되지 않은 상태라 수정할 수 없습니다.");
    }
}
