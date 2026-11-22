package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateEditViewResponse;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingBoardCardResponse;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosAttributeControl;
import com.example.serverprovision.provisioning.domain.BiosPage;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.enums.BiosComplexHint;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import com.example.serverprovision.provisioning.domain.vo.IntegerBounds;
import com.example.serverprovision.provisioning.domain.vo.PageId;
import com.example.serverprovision.provisioning.dto.response.BiosSetupPageResponse;
import com.example.serverprovision.provisioning.dto.response.BiosWidgetRowResponse;
import com.example.serverprovision.provisioning.service.BiosRedfishPayloadAssembler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * U2-2-2 CP4 — 상세(재조인 그룹·stale·Redfish 프리뷰·degraded) + 수정 편집기 overlay 단위 테스트.
 * 재조인·조립 로직이 실제로 실행되도록 조립기는 실 인스턴스, repository 와 해석기(S23-2-1 부터 따로 시험)만 mock.
 */
@ExtendWith(MockitoExtension.class)
class BiosSettingTemplateQueryServiceTest {

    @Mock BiosSettingTemplateRepository repository;
    @Mock com.example.serverprovision.provisioning.biossetting.BiosSettingTemplateUsageChecker usageChecker;
    @Mock BoardModelRepository boardModelRepository;
    @Mock BiosRegistryResolver registryResolver;

    private BiosSettingTemplateQueryService service;

    private static final String BOARD = "MS73-HB1";

    private static final com.example.serverprovision.provisioning.biossetting.vo.BiosVersion F44 =
            com.example.serverprovision.provisioning.biossetting.vo.BiosVersion.of("F44");

    @BeforeEach
    void setUp() {
        // S23-2-1 — 해석 규칙은 BiosRegistryResolverTest 가 본다. 여기서는 자료가 있는 보드(MS73-HB1)만 편집 가능으로 두고
        // 조회 서비스의 조립(재조인 · stale · Redfish 미리보기)만 본다.
        org.mockito.Mockito.lenient().when(registryResolver.available(any(BoardModel.class)))
                .thenAnswer(inv -> BOARD.equals(((BoardModel) inv.getArgument(0)).getModelName()));
        service = new BiosSettingTemplateQueryService(
                repository, usageChecker, boardModelRepository, registryResolver,
                new BiosRedfishPayloadAssembler(), JsonMapper.builder().build());
    }

    private void givenMenu(BiosSetupMenu menu) {
        org.mockito.Mockito.lenient().when(registryResolver.resolve(any(BoardModel.class))).thenReturn(
                new com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry(menu,
                        com.example.serverprovision.provisioning.biossetting.enums.BiosRegistrySource.TARGET,
                        com.example.serverprovision.provisioning.biossetting.vo.BiosVersionTarget.topBundle(F44),
                        F44, "2026-11-21 업로드", F44));
    }

    // FK 전환 — BoardModel 은 mock(getId/getModelName/getVendor 만 소비).
    private static BoardModel boardMock(Long id, String modelName) {
        BoardModel board = org.mockito.Mockito.mock(BoardModel.class);
        org.mockito.Mockito.lenient().when(board.getId()).thenReturn(id);
        org.mockito.Mockito.lenient().when(board.getModelName()).thenReturn(modelName);
        return board;
    }

    private static BiosAttribute enumAttr(String name, String menuPath, boolean resetRequired) {
        return new BiosAttribute(BiosAttributeName.of(name), BiosAttributeType.ENUMERATION,
                "  TPM State", null, menuPath, false, resetRequired, "Disable",
                List.of(new BiosEnumOption("Disable", "비활성"), new BiosEnumOption("Enable", "활성")),
                null, null);
    }

    private static BiosAttribute intAttr(String name, String menuPath) {
        return new BiosAttribute(BiosAttributeName.of(name), BiosAttributeType.INTEGER,
                "Link Timeout", null, menuPath, false, false, "1000",
                List.of(), new IntegerBounds(10, 10000, 10), null);
    }

    private static BiosSetupMenu menu(BiosAttribute... attrs) {
        Map<BiosAttributeName, BiosAttribute> registry = new LinkedHashMap<>();
        for (BiosAttribute a : attrs) registry.put(a.name(), a);
        // 편집기 overlay 테스트용 페이지 1장 — leaf 컨트롤로 registry 속성 전부 배치.
        List<com.example.serverprovision.provisioning.domain.BiosControl> controls = new java.util.ArrayList<>();
        for (BiosAttribute a : attrs) controls.add(new BiosAttributeControl(a.name(), BiosComplexHint.NONE));
        BiosPage page = new BiosPage(PageId.of("0x1"), PageId.ROOT, "Advanced", "0x0", List.copyOf(controls));
        return new BiosSetupMenu(BOARD, List.of(PageId.of("0x1")), Map.of(PageId.of("0x1"), page), registry, List.of());
    }

    private static BiosSettingTemplate template(Map<BiosAttributeName, BiosAttributeValue> values) {
        return BiosSettingTemplate.builder()
                .name("Rocky9 표준").description("설명").boardModel(boardMock(6L, BOARD))
                .values(new BiosSettingValues(values)).build();
    }

    @Test
    @DisplayName("findBoards — BoardModel 실데이터 + 카탈로그 보유 판정(catalogAvailable)")
    void findBoards_flagsCatalogAvailability() {
        BoardModel withCatalog = boardMock(6L, BOARD);
        BoardModel withoutCatalog = boardMock(3L, "RX1330M6");
        org.mockito.Mockito.lenient().when(withCatalog.getVendor()).thenReturn(com.example.serverprovision.management.board.enums.Vendor.GIGABYTE);
        org.mockito.Mockito.lenient().when(withoutCatalog.getVendor()).thenReturn(com.example.serverprovision.management.board.enums.Vendor.GIGABYTE);
        given(boardModelRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc())
                .willReturn(List.of(withCatalog, withoutCatalog));

        List<BiosSettingBoardCardResponse> boards = service.findBoards();

        assertThat(boards).hasSize(2);
        assertThat(boards.get(0).catalogAvailable()).isTrue();   // MS73-HB1 — properties 등록
        assertThat(boards.get(1).catalogAvailable()).isFalse();  // RX1330M6 — 카탈로그 미보유 → UI disabled
    }

    @Test
    @DisplayName("findDetail — MenuPath 그룹 + DisplayName 라벨 + enum 표시명 + default→stored + resetRequired OR")
    void findDetail_joinsAndGroups() {
        Map<BiosAttributeName, BiosAttributeValue> values = new LinkedHashMap<>();
        values.put(BiosAttributeName.of("TCG003"), BiosAttributeValue.ofString("Enable"));
        values.put(BiosAttributeName.of("IIO0012"), BiosAttributeValue.ofLong(500L));
        BiosSettingTemplate fixture = template(values);
        given(repository.findById(1L)).willReturn(Optional.of(fixture));
        givenMenu(menu(
                enumAttr("TCG003", "./Advanced/Trusted Computing", true),
                intAttr("IIO0012", "./Chipset/IIO")));

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.catalogMissing()).isFalse();
        assertThat(detail.groups()).hasSize(2);
        BiosSettingTemplateDetailResponse.Group tpm = detail.groups().get(0);
        assertThat(tpm.menuPath()).isEqualTo("./Advanced/Trusted Computing");
        BiosSettingTemplateDetailResponse.Entry entry = tpm.entries().get(0);
        // 라벨 = trimmed DisplayName, 값 표시 = valueDisplayName(원시값은 raw 로 보존).
        assertThat(entry.displayName()).isEqualTo("TPM State");
        assertThat(entry.defaultDisplay()).isEqualTo("비활성");
        assertThat(entry.storedDisplay()).isEqualTo("활성");
        assertThat(entry.storedRaw()).isEqualTo("Enable");
        assertThat(entry.resetRequired()).isTrue();
        // resetRequired OR — TPM 이 true 이므로 전체 true.
        assertThat(detail.redfish().resetRequired()).isTrue();
    }

    @Test
    @DisplayName("findDetail — Redfish body 는 저장 flat 의 무변환 투영(타입 보존 + Attributes 래핑)")
    void findDetail_redfishBodyMirrorsStoredValues() {
        Map<BiosAttributeName, BiosAttributeValue> values = new LinkedHashMap<>();
        values.put(BiosAttributeName.of("IIO0012"), BiosAttributeValue.ofLong(500L));
        BiosSettingTemplate fixture = template(values);
        given(repository.findById(1L)).willReturn(Optional.of(fixture));
        givenMenu(menu(intAttr("IIO0012", "./Chipset/IIO")));

        BiosSettingTemplateDetailResponse.RedfishPreview redfish = service.findDetail(1L).redfish();

        assertThat(redfish.method()).isEqualTo("PATCH");
        assertThat(redfish.target()).isEqualTo("/redfish/v1/Systems/Self/Bios/SD");
        // 타입 보존: 정수는 따옴표 없는 숫자.
        assertThat(redfish.bodyJson()).contains("\"Attributes\"").contains("\"IIO0012\" : 500");
        assertThat(redfish.resetRequired()).isFalse();
    }

    @Test
    @DisplayName("findDetail — registry 에 없어진 저장 속성은 stale 로 분리(경고), 나머지는 정상 그룹")
    void findDetail_staleSeparated() {
        Map<BiosAttributeName, BiosAttributeValue> values = new LinkedHashMap<>();
        values.put(BiosAttributeName.of("TCG003"), BiosAttributeValue.ofString("Enable"));
        values.put(BiosAttributeName.of("OLD0001_Removed"), BiosAttributeValue.ofString("Legacy"));
        BiosSettingTemplate fixture = template(values);
        given(repository.findById(1L)).willReturn(Optional.of(fixture));
        givenMenu(menu(enumAttr("TCG003", "./Advanced/TC", false)));

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.groups()).hasSize(1);
        assertThat(detail.stale()).singleElement()
                .satisfies(s -> {
                    assertThat(s.attributeName()).isEqualTo("OLD0001_Removed");
                    assertThat(s.storedRaw()).isEqualTo("Legacy");
                });
        // stale 도 Redfish body 에는 포함(silent drop 금지 — 실행 시 전송될 저장분 그대로).
        assertThat(detail.redfish().bodyJson()).contains("OLD0001_Removed");
    }

    @Test
    @DisplayName("findDetail — 보드가 카탈로그 목록에서 사라짐 → catalogMissing + 전건 stale(raw) degraded")
    void findDetail_catalogMissing_degraded() {
        Map<BiosAttributeName, BiosAttributeValue> values = new LinkedHashMap<>();
        values.put(BiosAttributeName.of("TCG003"), BiosAttributeValue.ofString("Enable"));
        BiosSettingTemplate fixture = template(values);
        given(repository.findById(1L)).willReturn(Optional.of(fixture));
        given(registryResolver.available(any(BoardModel.class))).willReturn(false);   // S23-2-1 — 자료 없는 보드

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.catalogMissing()).isTrue();
        assertThat(detail.groups()).isEmpty();
        assertThat(detail.stale()).hasSize(1);
        // degraded 여도 Redfish body 는 저장 flat 만으로 조립 가능.
        assertThat(detail.redfish().bodyJson()).contains("TCG003");
    }

    @Test
    @DisplayName("findDetail — properties 에는 있으나 카탈로그 파일이 사라진 보드 → degraded, 로더 미호출 (HF14 앵커 ③)")
    void findDetail_catalogFileMissing_degradedWithoutLoader() {
        Map<BiosAttributeName, BiosAttributeValue> values = new LinkedHashMap<>();
        values.put(BiosAttributeName.of("TCG003"), BiosAttributeValue.ofString("Enable"));
        BiosSettingTemplate fixture = template(values);
        given(repository.findById(1L)).willReturn(Optional.of(fixture));
        // 편집기 가드와 같은 판정 — 자료가 없으면 available=false(종전 파일 경로의 IO 실패 500 은 사라졌다).
        given(registryResolver.available(any(BoardModel.class))).willReturn(false);

        BiosSettingTemplateDetailResponse detail = service.findDetail(1L);

        assertThat(detail.catalogMissing()).isTrue();
        assertThat(detail.stale()).hasSize(1);
        org.mockito.Mockito.verify(registryResolver, org.mockito.Mockito.never()).resolve(any(BoardModel.class));
    }

    @Test
    @DisplayName("editorViewFor — storedValue 는 위젯 선택값으로만 주입되고 diff 기준선(defaultValue)은 불변")
    void editorViewFor_overlaysStoredValueOnly() {
        Map<BiosAttributeName, BiosAttributeValue> values = new LinkedHashMap<>();
        values.put(BiosAttributeName.of("TCG003"), BiosAttributeValue.ofString("Enable"));
        BiosSettingTemplate saved = template(values);
        given(repository.findById(1L)).willReturn(Optional.of(saved));
        givenMenu(menu(
                enumAttr("TCG003", "./Advanced/TC", false),
                intAttr("IIO0012", "./Chipset/IIO")));

        BiosSettingTemplateEditViewResponse editView = service.editorViewFor(1L);
        BiosSetupPageResponse bios = editView.bios();

        BiosWidgetRowResponse tpm = (BiosWidgetRowResponse) bios.pages().get(0).rows().get(0);
        BiosWidgetRowResponse timeout = (BiosWidgetRowResponse) bios.pages().get(0).rows().get(1);
        // 저장된 속성만 storedValue 보유, 기준선은 registry 기본값 그대로.
        assertThat(tpm.storedValue()).isEqualTo("Enable");
        assertThat(tpm.defaultValue()).isEqualTo("Disable");
        assertThat(timeout.storedValue()).isNull();
        assertThat(timeout.defaultValue()).isEqualTo("1000");
        assertThat(editView.name()).isEqualTo("Rocky9 표준");
    }

    @Test
    @DisplayName("editorView — 카탈로그 보유 보드 → 편집기 뷰모델(페이지 · 위젯)")
    void editorView_catalogAvailable_returnsPages() {
        BoardModel withCatalog = boardMock(6L, BOARD);
        given(boardModelRepository.findByIdAndIsDeletedFalse(6L)).willReturn(Optional.of(withCatalog));
        givenMenu(menu(enumAttr("TCG003", "./Advanced/TC", false)));

        BiosSetupPageResponse bios = service.editorView(6L);

        assertThat(bios.pages()).hasSize(1);
        assertThat(bios.pages().get(0).rows()).hasSize(1);
    }

    @Test
    @DisplayName("editorView — 카탈로그 미보유 보드(direct GET) → BiosCatalogNotFoundException, 로더 미호출 (HF14)")
    void editorView_catalogMissing_throwsNotFound() {
        BoardModel withoutCatalog = boardMock(3L, "RX1330M6");
        given(boardModelRepository.findByIdAndIsDeletedFalse(3L)).willReturn(Optional.of(withoutCatalog));

        assertThatThrownBy(() -> service.editorView(3L))
                .isInstanceOf(BiosCatalogNotFoundException.class)
                .hasMessageContaining("RX1330M6");
        org.mockito.Mockito.verify(registryResolver, org.mockito.Mockito.never()).resolve(any(BoardModel.class));
    }

    @Test
    @DisplayName("editorViewFor — 템플릿의 보드가 카탈로그 미보유 → BiosCatalogNotFoundException (수정 버튼 disabled 의 서버 안전망)")
    void editorViewFor_catalogMissing_throwsNotFound() {
        Map<BiosAttributeName, BiosAttributeValue> values = new LinkedHashMap<>();
        values.put(BiosAttributeName.of("TCG003"), BiosAttributeValue.ofString("Enable"));
        BiosSettingTemplate saved = BiosSettingTemplate.builder()
                .name("구형 보드").description("설명").boardModel(boardMock(3L, "RX1330M6"))
                .values(new BiosSettingValues(values)).build();
        given(repository.findById(2L)).willReturn(Optional.of(saved));

        assertThatThrownBy(() -> service.editorViewFor(2L))
                .isInstanceOf(BiosCatalogNotFoundException.class);
    }

    @Test
    @DisplayName("findDetail — 없는 id → BiosSettingTemplateNotFoundException")
    void findDetail_notFound() {
        given(repository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.findDetail(99L))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);
    }
}
