package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.provisioning.domain.vo.BiosMenuPath;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.BiosSettingTemplateUsageChecker;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateEditViewResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateSummaryResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse.Badge;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import com.example.serverprovision.provisioning.domain.vo.IntegerBounds;
import com.example.serverprovision.provisioning.dto.response.BiosWidgetRowResponse;
import com.example.serverprovision.provisioning.service.BiosRedfishPayloadAssembler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Sort;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosTemplateFixtures.enumAttr;
import static com.example.serverprovision.support.BiosTemplateFixtures.menu;
import static com.example.serverprovision.support.BiosTemplateFixtures.readOnly;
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
 * 이미 있는 템플릿의 목록, 상세, 수정 편집 화면. 화면은 기준 펌웨어의 자료로 그린다.
 * 정책은 실제 것을 쓰고 자료를 여는 해석기만 대역으로 세운다. 굽기 목표가 기준과 다른 메인보드에서 본다(F33 이 최신, 기준은 F32).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosSettingTemplateQueryServiceTest {

    @Mock BiosSettingTemplateRepository repository;
    @Mock BiosSettingTemplateUsageChecker usageChecker;
    @Mock BiosRepository biosRepository;
    @Mock BiosRegistryResolver registryResolver;

    private BiosSettingTemplateQueryService service;

    private final BoardModel board = board(6L, "MS73-HB1");
    private final BoardBIOS f33 = approvedFirmware(1L, board, "F33");
    private final BoardBIOS f32 = approvedFirmware(2L, board, "F32");
    private final BoardBIOS f31 = approvedFirmware(3L, board, "F31");

    @BeforeEach
    void setUp() {
        service = new BiosSettingTemplateQueryService(repository, usageChecker,
                new BiosSettingTemplateDeletePolicy(usageChecker, templateId -> false), biosRepository, registryResolver,
                new BiosTemplateFirmwarePolicy(registryResolver), new BiosRedfishPayloadAssembler(), JsonMapper.builder().build());
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(6L)).willReturn(List.of(f33, f32, f31));
        given(registryResolver.hasMaterials(any())).willReturn(true);
    }

    private void materials(BoardBIOS firmware, BiosSetupMenu menu) {
        given(registryResolver.resolve(firmware)).willReturn(resolved(firmware, menu));
        given(registryResolver.materialsOf(firmware)).willReturn(Optional.of(resolved(firmware, menu)));
    }

    private static BiosAttribute tpm(boolean resetRequired) {
        return new BiosAttribute(BiosAttributeName.of("TCG003"), BiosAttributeType.ENUMERATION,
                "  TPM State", null, new BiosMenuPath("./Advanced/Trusted Computing"), false, resetRequired, "Disable",
                List.of(new BiosEnumOption("Disable", "비활성"), new BiosEnumOption("Enable", "활성")), null, null);
    }

    private static BiosAttribute timeout() {
        return new BiosAttribute(BiosAttributeName.of("IIO0012"), BiosAttributeType.INTEGER,
                "Link Timeout", null, new BiosMenuPath("./Chipset/IIO"), false, false, "1000",
                List.of(), new IntegerBounds(10, 10000, 10), null);
    }

    private BiosSettingTemplate saved(BiosSettingValues values, BoardBIOS... compatible) {
        BiosSettingTemplate template = template(1L, "Rocky9 표준", f32, values, compatible);
        given(repository.findById(1L)).willReturn(Optional.of(template));
        return template;
    }

    /* ─────────────────────────── 목록 ─────────────────────────── */

    @Test
    @DisplayName("목록: 행마다 기준 펌웨어의 버전과 표지가 실린다. 굽기 목표가 기준이면 '최신' 이 붙는다")
    void findAll_carriesBaseFirmware() {
        BiosSettingTemplate onLatest = template(2L, "최신 기준", f33, values("TCG003", "Enable"));
        BiosSettingTemplate onOlder = template(1L, "이전 기준", f32, values("TCG003", "Enable"));
        given(repository.findAll(any(Sort.class))).willReturn(List.of(onLatest, onOlder));
        given(usageChecker.isInUse(1L)).willReturn(true);

        List<BiosSettingTemplateSummaryResponse> rows = service.findAll();

        assertThat(rows).extracting(row -> row.baseFirmware().version()).containsExactly("F33", "F32");
        assertThat(rows.get(0).baseFirmware().badges()).containsExactly(new Badge("최신", "n-badge-blue"));
        assertThat(rows.get(1).baseFirmware().badges()).isEmpty();
        assertThat(rows.get(1).inUse()).isTrue();
        // 같은 메인보드의 템플릿이 여럿이어도 그 메인보드의 펌웨어 목록은 한 번만 읽는다
        verify(biosRepository).findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(6L);
    }

    /* ─────────────────────────── 상세 ─────────────────────────── */

    @Test
    @DisplayName("상세: 기준 펌웨어의 자료로 메뉴 경로별로 묶고, 화면 이름과 선택지의 표시 이름으로 보인다")
    void findDetail_joinsAgainstBaseFirmware() {
        Map<BiosAttributeName, BiosAttributeValue> values = new LinkedHashMap<>();
        values.put(BiosAttributeName.of("TCG003"), BiosAttributeValue.ofString("Enable"));
        values.put(BiosAttributeName.of("IIO0012"), BiosAttributeValue.ofLong(500L));
        saved(new BiosSettingValues(values));
        materials(f32, menu(tpm(true), timeout()));

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.editBlocked()).isFalse();
        assertThat(detail.baseFirmware().version()).isEqualTo("F32");
        assertThat(detail.baseOrigin()).isEqualTo("2026-11-30 업로드");
        assertThat(detail.groups()).hasSize(2);
        BiosSettingTemplateDetailResponse.Entry entry = detail.groups().get(0).entries().get(0);
        assertThat(detail.groups().get(0).menuPath()).isEqualTo("./Advanced/Trusted Computing");
        assertThat(entry.displayName()).isEqualTo("TPM State");
        assertThat(entry.defaultDisplay()).isEqualTo("비활성");
        assertThat(entry.storedDisplay()).isEqualTo("활성");
        assertThat(entry.storedRaw()).isEqualTo("Enable");
        assertThat(detail.redfish().resetRequired()).isTrue();
        // 굽기 목표인 F33 의 자료는 열지 않는다
        verify(registryResolver, never()).resolve(f33);
    }

    @Test
    @DisplayName("상세: Redfish 요청 본문은 저장한 값을 타입 그대로 Attributes 에 담는다")
    void findDetail_redfishBodyMirrorsStoredValues() {
        Map<BiosAttributeName, BiosAttributeValue> values = new LinkedHashMap<>();
        values.put(BiosAttributeName.of("IIO0012"), BiosAttributeValue.ofLong(500L));
        saved(new BiosSettingValues(values));
        materials(f32, menu(timeout()));

        BiosSettingTemplateDetailResponse.RedfishPreview redfish = service.findDetail(1L).redfish();

        assertThat(redfish.method()).isEqualTo("PATCH");
        assertThat(redfish.target()).isEqualTo("/redfish/v1/Systems/Self/Bios/SD");
        assertThat(redfish.bodyJson()).contains("\"Attributes\"").contains("\"IIO0012\" : 500");
        assertThat(redfish.resetRequired()).isFalse();
    }

    @Test
    @DisplayName("상세: 기준 펌웨어의 속성 JSON 과 어긋난 값은 따로 가르고 사유를 붙인다. 없는 속성, 읽기 전용, 허용 값이 아닌 값")
    void findDetail_staleSeparatedWithReason() {
        saved(values("TCG003", "Enable", "OLD0001", "Legacy", "RO1", "On", "E2", "Disabled"));
        materials(f32, menu(tpm(false), readOnly(enumAttr("RO1", "Lock", "On", "On", "Off")),
                enumAttr("E2", "SpeedStep", "Enable", "Enable", "Disable")));

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.groups()).hasSize(1);
        assertThat(detail.stale())
                .extracting(BiosSettingTemplateDetailResponse.StaleEntry::attributeName,
                        BiosSettingTemplateDetailResponse.StaleEntry::detail)
                .containsExactly(
                        org.assertj.core.api.Assertions.tuple("OLD0001", "이 BIOS 에 없는 항목"),
                        org.assertj.core.api.Assertions.tuple("RO1", "이 BIOS 에서 바꿀 수 없는 항목"),
                        org.assertj.core.api.Assertions.tuple("E2", "Disabled(허용 값: Enable, Disable)"));
        // 어긋난 값도 Redfish 본문에는 저장한 그대로 실린다
        assertThat(detail.redfish().bodyJson()).contains("OLD0001");
    }

    @Test
    @DisplayName("상세: 호환 펌웨어를 순위 순으로 보이고, 값이 맞지 않는 펌웨어에 불일치 표지를 단다")
    void findDetail_compatibleFirmwares() {
        saved(values("E2", "Disable"), f31, f33);
        materials(f32, menu(enumAttr("E2", "SpeedStep", "Enable", "Enable", "Disable")));
        materials(f33, menu(enumAttr("E2", "SpeedStep", "Enable", "Enable", "Disable")));
        materials(f31, menu(enumAttr("E2", "SpeedStep", "Enabled", "Enabled", "Disabled")));

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.compatibleFirmwares())
                .extracting(c -> c.firmware().version(), BiosSettingTemplateDetailResponse.CompatibleFirmware::mismatched)
                .containsExactly(
                        org.assertj.core.api.Assertions.tuple("F33", false),
                        org.assertj.core.api.Assertions.tuple("F31", true));
        assertThat(detail.compatibleFirmwares().get(0).firmware().badges()).containsExactly(new Badge("최신", "n-badge-blue"));
    }

    @Test
    @DisplayName("상세: 승인이 취소된 호환 펌웨어는 미검증 표지로 남고, 그 자료로는 대 보지 않는다")
    void findDetail_revokedCompatibleIsNotJudged() {
        saved(values("E2", "Disable"), f31);
        f31.revokeApproval("root", com.example.serverprovision.support.BiosMaterialFixtures.AT);
        materials(f32, menu(enumAttr("E2", "SpeedStep", "Enable", "Enable", "Disable")));

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.compatibleFirmwares()).singleElement().satisfies(compatible -> {
            assertThat(compatible.firmware().badges()).containsExactly(new Badge("미검증", "n-badge-gray"));
            assertThat(compatible.mismatched()).isFalse();
        });
        verify(registryResolver, never()).resolve(f31);
        verify(registryResolver, never()).materialsOf(f31);
    }

    @Test
    @DisplayName("상세: 기준 펌웨어의 승인이 취소되면 수정이 막힌 사유를 내고, 저장한 값을 사유 없이 원래 값 그대로 보인다")
    void findDetail_baseRevoked_degraded() {
        saved(values("TCG003", "Enable"));
        f32.revokeApproval("root", com.example.serverprovision.support.BiosMaterialFixtures.AT);

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.editBlocked()).isTrue();
        assertThat(detail.editBlockReason())
                .isEqualTo("기준 펌웨어가 승인되지 않은 상태라 수정할 수 없습니다. 기준 펌웨어를 승인하거나 다른 펌웨어를 기준으로 복제해야 합니다.");
        assertThat(detail.baseFirmware().badges()).containsExactly(new Badge("미검증", "n-badge-gray"));
        assertThat(detail.baseOrigin()).isNull();
        assertThat(detail.groups()).isEmpty();
        assertThat(detail.stale()).singleElement().satisfies(entry -> {
            assertThat(entry.attributeName()).isEqualTo("TCG003");
            assertThat(entry.storedRaw()).isEqualTo("Enable");
            assertThat(entry.detail()).isNull();
        });
        assertThat(detail.redfish().bodyJson()).contains("TCG003");
        verify(registryResolver, never()).resolve(any());
    }

    @Test
    @DisplayName("상세: 기준 펌웨어의 자료를 읽을 수 없으면 예외 없이 수정이 막힌 사유를 내고, 저장한 값을 원래 값 그대로 보인다")
    void findDetail_baseUnreadable_degraded() {
        saved(values("TCG003", "Enable"));
        given(registryResolver.hasUnreadableMaterials(f32)).willReturn(true);

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.editBlocked()).isTrue();
        assertThat(detail.editBlockReason())
                .isEqualTo("기준 펌웨어의 BIOS 자료를 읽을 수 없어 수정할 수 없습니다. 다른 펌웨어를 기준으로 복제해야 합니다.");
        assertThat(detail.groups()).isEmpty();
        assertThat(detail.stale()).singleElement().satisfies(entry -> {
            assertThat(entry.storedRaw()).isEqualTo("Enable");
            assertThat(entry.detail()).isNull();
        });
        verify(registryResolver, never()).resolve(any());
    }

    @Test
    @DisplayName("수정 화면: 기준 펌웨어의 자료를 읽을 수 없으면 404 이고 사유에 다음에 할 일이 실린다")
    void editorViewFor_baseUnreadable_throwsNotFound() {
        saved(values("TCG003", "Enable"));
        given(registryResolver.hasUnreadableMaterials(f32)).willReturn(true);

        assertThatThrownBy(() -> service.editorViewFor(1L))
                .isInstanceOf(BiosCatalogNotFoundException.class)
                .hasMessage("기준 펌웨어의 BIOS 자료를 읽을 수 없어 수정할 수 없습니다. 다른 펌웨어를 기준으로 복제해야 합니다.");
        verify(registryResolver, never()).resolve(any());
    }

    @Test
    @DisplayName("상세: 없는 id 는 404")
    void findDetail_notFound() {
        given(repository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.findDetail(99L))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);
    }

    /* ─────────────────────────── 수정 편집 화면 ─────────────────────────── */

    @Test
    @DisplayName("수정 화면: 저장한 값은 선택 칸에만 채우고 기준선(기본값)은 그대로다. 기준 펌웨어와 호환 목록을 함께 든다")
    void editorViewFor_overlaysStoredValueOnly() {
        saved(values("TCG003", "Enable"), f31, f33);
        materials(f32, menu(tpm(false), timeout()));

        BiosSettingTemplateEditViewResponse editView = service.editorViewFor(1L);

        BiosWidgetRowResponse tpmRow = (BiosWidgetRowResponse) editView.bios().pages().get(0).rows().get(0);
        BiosWidgetRowResponse timeoutRow = (BiosWidgetRowResponse) editView.bios().pages().get(0).rows().get(1);
        assertThat(tpmRow.storedValue()).isEqualTo("Enable");
        assertThat(tpmRow.defaultValue()).isEqualTo("Disable");
        assertThat(timeoutRow.storedValue()).isNull();
        assertThat(timeoutRow.defaultValue()).isEqualTo("1000");
        assertThat(editView.name()).isEqualTo("Rocky9 표준");
        assertThat(editView.baseFirmware().version()).isEqualTo("F32");
        assertThat(editView.baseOrigin()).isEqualTo("2026-11-30 업로드");
        assertThat(editView.compatibleBiosIds()).containsExactly(1L, 3L);
    }

    @Test
    @DisplayName("수정 화면: 굽기 목표가 바뀌어도 기준 펌웨어의 자료로 연다")
    void editorViewFor_usesBaseEvenWhenFlashTargetDiffers() {
        saved(values("TCG003", "Enable"));
        materials(f32, menu(tpm(false)));

        service.editorViewFor(1L);

        verify(registryResolver).resolve(f32);
        verify(registryResolver, never()).resolve(f33);
    }

    @Test
    @DisplayName("수정 화면: 기준 펌웨어가 휴지통에 있으면 404 이고 사유에 다음에 할 일이 실린다")
    void editorViewFor_baseInTrash_throwsNotFound() {
        BoardBIOS trashed = BoardBIOS.builder().id(9L).boardModel(board).name("BIOS F30").version("F30")
                .versionRank(4).isEnabled(true).isDeleted(true).build();
        trashed.approve("root", com.example.serverprovision.support.BiosMaterialFixtures.AT);
        given(repository.findById(2L)).willReturn(Optional.of(template(2L, "옛 기준", trashed, values("TCG003", "Enable"))));

        assertThatThrownBy(() -> service.editorViewFor(2L))
                .isInstanceOf(BiosCatalogNotFoundException.class)
                .hasMessage("기준 펌웨어가 휴지통에 있어 수정할 수 없습니다. 기준 펌웨어를 복구하거나 다른 펌웨어를 기준으로 복제해야 합니다.");
        verify(registryResolver, never()).resolve(any());
    }
}
