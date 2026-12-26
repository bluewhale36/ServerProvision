package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateStaleException;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.BiosSettingTemplateUsageChecker;
import com.example.serverprovision.provisioning.biossetting.dto.request.BiosSettingTemplateCreateRequest;
import com.example.serverprovision.provisioning.biossetting.dto.request.BiosSettingTemplateUpdateRequest;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateSummaryResponse;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.enums.BiosStaleKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateInUseException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosTemplateFirmwareRejectedException;
import com.example.serverprovision.provisioning.biossetting.exception.DuplicateBiosSettingTemplateNameException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import com.example.serverprovision.provisioning.domain.vo.IntegerBounds;
import com.example.serverprovision.provisioning.domain.vo.PasswordLength;
import com.example.serverprovision.provisioning.exception.InvalidBiosValueException;
import com.example.serverprovision.provisioning.exception.UnknownBiosAttributeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 템플릿의 작성, 수정, 삭제. 값의 검증과 타입 변환은 실제 {@link BiosAttributeType} 과 {@link BiosTemplateValueCoercer} 가 돌고,
 * 펌웨어의 자격과 불일치 판정은 정책을 대역으로 세워 서비스가 그 답을 어떻게 다루는지를 본다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosSettingTemplateCommandServiceTest {

    @Mock BiosSettingTemplateRepository repository;
    @Mock BiosRepository biosRepository;
    @Mock BiosRegistryResolver registryResolver;
    @Mock BiosTemplateFirmwarePolicy policy;
    @Spy BiosTemplateValueCoercer coercer = new BiosTemplateValueCoercer();
    @Mock BiosSettingTemplateUsageChecker usageChecker;
    @Mock BiosSettingTemplateDeletePolicy deletePolicy;
    @InjectMocks BiosSettingTemplateCommandService service;

    private static final long BOARD_ID = 2L;

    private final BoardModel board = board(BOARD_ID, "MS74-HB0");
    private final BoardBIOS f33 = approvedFirmware(31L, board, "F33");
    private final BoardBIOS f32 = approvedFirmware(32L, board, "F32");
    private final BoardBIOS f31 = approvedFirmware(33L, board, "F31");

    private static BiosAttribute enumAttr(String name) {
        return new BiosAttribute(BiosAttributeName.of(name), BiosAttributeType.ENUMERATION,
                "Power Performance Tuning", null, null, false, false, "BIOS Controls EPB",
                List.of(new BiosEnumOption("BIOS Controls EPB", "BIOS"), new BiosEnumOption("OS Controls EPB", "OS")),
                null, null);
    }

    private static BiosAttribute intAttr(String name) {
        return new BiosAttribute(BiosAttributeName.of(name), BiosAttributeType.INTEGER,
                "Link Training Timeout", null, null, false, false, "1000",
                List.of(), new IntegerBounds(10, 10000, 10), null);
    }

    private static BiosAttribute passwordAttr(String name) {
        return new BiosAttribute(BiosAttributeName.of(name), BiosAttributeType.PASSWORD,
                "Administrator Password", null, null, false, false, null,
                List.of(), null, new PasswordLength(8, 20));
    }

    private static BiosAttribute readOnlyAttr(String name) {
        return new BiosAttribute(BiosAttributeName.of(name), BiosAttributeType.ENUMERATION,
                "Firmware Version", null, null, true, false, "v1",
                List.of(new BiosEnumOption("v1", "v1")), null, null);
    }

    /** 기준 펌웨어의 자료. 서비스는 이 메뉴로 값을 검증한다. */
    private void baseRegistry(BoardBIOS base, BiosAttribute... attrs) {
        Map<BiosAttributeName, BiosAttribute> registry = new LinkedHashMap<>();
        for (BiosAttribute a : attrs) registry.put(a.name(), a);
        BiosSetupMenu menu = new BiosSetupMenu("MS74-HB0", List.of(), Map.of(), registry, List.of());
        given(registryResolver.resolve(base))
                .willReturn(ResolvedBiosRegistry.of(menu, BiosVersion.of(base.getVersion()), "2026-11-30 업로드"));
    }

    private void eligible(BoardBIOS... firmwares) {
        for (BoardBIOS firmware : firmwares) {
            given(policy.eligibilityBlock(firmware)).willReturn(Optional.empty());
        }
    }

    private BiosSettingTemplateCreateRequest createRequest(Map<String, String> attributes) {
        return new BiosSettingTemplateCreateRequest("Rocky9 표준", "설명", f33.getId(), attributes);
    }

    /* ─────────────────────────── 작성 ─────────────────────────── */

    @Test
    @DisplayName("작성: 고른 펌웨어가 기준이 되고 메인보드는 그 펌웨어의 메인보드다. 값은 타입을 입혀 저장하고 읽기 전용은 뺀다")
    void create_validatesAndCoerces() {
        given(repository.existsByName("Rocky9 표준")).willReturn(false);
        given(biosRepository.findById(f33.getId())).willReturn(Optional.of(f33));
        eligible(f33);
        baseRegistry(f33, enumAttr("E1"), intAttr("I1"), readOnlyAttr("RO1"));
        given(repository.save(any())).willAnswer(inv -> inv.getArgument(0));

        BiosSettingTemplateSummaryResponse response = service.create(createRequest(Map.of(
                "E1", "OS Controls EPB", "I1", "500", "RO1", "v1")));

        ArgumentCaptor<BiosSettingTemplate> captor = ArgumentCaptor.forClass(BiosSettingTemplate.class);
        verify(repository).save(captor.capture());
        BiosSettingTemplate saved = captor.getValue();
        assertThat(saved.getBaseBios()).isSameAs(f33);
        assertThat(saved.getBoardModel()).isSameAs(board);
        assertThat(saved.getCompatibleFirmwares()).isEmpty();
        assertThat(saved.getValues().size()).isEqualTo(2);
        assertThat(saved.getValues().entries().get(BiosAttributeName.of("E1")).jsonValue()).isEqualTo("OS Controls EPB");
        assertThat(saved.getValues().entries().get(BiosAttributeName.of("I1")).jsonValue()).isEqualTo(500L);
        assertThat(response.attributeCount()).isEqualTo(2);
        assertThat(response.baseFirmware().version()).isEqualTo("F33");
    }

    @Test
    @DisplayName("작성: 이름이 이미 있으면 409")
    void create_duplicateName_throws409() {
        given(repository.existsByName("Rocky9 표준")).willReturn(true);

        assertThatThrownBy(() -> service.create(createRequest(Map.of("E1", "OS Controls EPB"))))
                .isInstanceOf(DuplicateBiosSettingTemplateNameException.class);
    }

    @Test
    @DisplayName("작성: 없는 펌웨어를 기준으로 보내면 404")
    void create_unknownFirmware_throws404() {
        given(repository.existsByName(any())).willReturn(false);
        given(biosRepository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new BiosSettingTemplateCreateRequest(
                "Rocky9 표준", null, 99L, Map.of("E1", "OS Controls EPB"))))
                .isInstanceOf(BiosNotFoundException.class);
    }

    @Test
    @DisplayName("작성: 승인되지 않은 펌웨어를 기준으로 보내면 409 이고 그 자료를 열지 않는다")
    void create_unapprovedBase_rejected() {
        BoardBIOS f29 = firmware(34L, board, "F29");
        given(repository.existsByName(any())).willReturn(false);
        given(biosRepository.findById(f29.getId())).willReturn(Optional.of(f29));
        given(policy.eligibilityBlock(f29)).willReturn(Optional.of(BiosTemplateFirmwareBlock.NOT_APPROVED));

        assertThatThrownBy(() -> service.create(new BiosSettingTemplateCreateRequest(
                "Rocky9 표준", null, f29.getId(), Map.of("E1", "OS Controls EPB"))))
                .isInstanceOf(BiosTemplateFirmwareRejectedException.class)
                .hasMessage("BIOS 펌웨어 F29: 승인되지 않은 펌웨어는 고를 수 없습니다.");
        verify(registryResolver, never()).resolve(any());
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("작성: 휴지통의 펌웨어를 기준으로 보내면 409")
    void create_trashedBase_rejected() {
        given(repository.existsByName(any())).willReturn(false);
        given(biosRepository.findById(f33.getId())).willReturn(Optional.of(f33));
        given(policy.eligibilityBlock(f33)).willReturn(Optional.of(BiosTemplateFirmwareBlock.IN_TRASH));

        assertThatThrownBy(() -> service.create(createRequest(Map.of("E1", "OS Controls EPB"))))
                .isInstanceOf(BiosTemplateFirmwareRejectedException.class)
                .hasMessage("BIOS 펌웨어 F33: 휴지통에 있는 펌웨어는 고를 수 없습니다.");
    }

    @Test
    @DisplayName("작성: 기준 펌웨어의 속성 JSON 에 없는 속성은 404")
    void create_unknownAttribute_throws() {
        given(repository.existsByName(any())).willReturn(false);
        given(biosRepository.findById(f33.getId())).willReturn(Optional.of(f33));
        eligible(f33);
        baseRegistry(f33, enumAttr("E1"));

        assertThatThrownBy(() -> service.create(createRequest(Map.of("GHOST", "x"))))
                .isInstanceOf(UnknownBiosAttributeException.class);
    }

    @Test
    @DisplayName("작성: 기준 펌웨어의 허용 값이 아닌 값은 400")
    void create_invalidValue_throws() {
        given(repository.existsByName(any())).willReturn(false);
        given(biosRepository.findById(f33.getId())).willReturn(Optional.of(f33));
        eligible(f33);
        baseRegistry(f33, enumAttr("E1"));

        assertThatThrownBy(() -> service.create(createRequest(Map.of("E1", "허용되지 않은 값"))))
                .isInstanceOf(InvalidBiosValueException.class);
    }

    @Test
    @DisplayName("작성: 비밀번호 속성은 400 이다. 화면은 그 선택 칸을 내지 않는다")
    void create_passwordAttribute_rejected() {
        given(repository.existsByName(any())).willReturn(false);
        given(biosRepository.findById(f33.getId())).willReturn(Optional.of(f33));
        eligible(f33);
        baseRegistry(f33, passwordAttr("PW1"));

        assertThatThrownBy(() -> service.create(createRequest(Map.of("PW1", "secret1234"))))
                .isInstanceOf(InvalidBiosValueException.class)
                .hasMessageContaining("템플릿에 담을 수 없는");
    }

    @Test
    @DisplayName("작성: 유효한 변경분이 0 건이면 400 이다. 읽기 전용만 보낸 요청도 그렇다")
    void create_emptyDiff_rejected() {
        given(repository.existsByName(any())).willReturn(false);
        given(biosRepository.findById(f33.getId())).willReturn(Optional.of(f33));
        eligible(f33);
        baseRegistry(f33, readOnlyAttr("RO1"));

        assertThatThrownBy(() -> service.create(createRequest(Map.of("RO1", "v1"))))
                .isInstanceOf(InvalidBiosValueException.class)
                .hasMessageContaining("변경된 속성이 없습니다");
    }

    /* ─────────────────────────── 수정 ─────────────────────────── */

    /** 수정 화면을 열 때의 템플릿 버전. 요청이 같은 값을 실어야 저장된다. */
    private static final Long VERSION = 3L;

    private BiosSettingTemplate savedTemplate(BoardBIOS... compatible) {
        BiosSettingTemplate template = BiosSettingTemplate.builder()
                .name("Rocky9 표준").description("설명").baseBios(f33)
                .values(new BiosSettingValues(Map.of(
                        BiosAttributeName.of("E1"), BiosAttributeValue.ofString("OS Controls EPB"))))
                .build();
        ReflectionTestUtils.setField(template, "id", 1L);
        ReflectionTestUtils.setField(template, "version", VERSION);
        template.update(template.getName(), template.getDescription(), template.getValues(), List.of(compatible));
        given(repository.findById(1L)).willReturn(Optional.of(template));
        return template;
    }

    private void sameBoard(BoardBIOS... firmwares) {
        for (BoardBIOS firmware : firmwares) {
            given(biosRepository.findByIdAndBoardModel_Id(firmware.getId(), BOARD_ID)).willReturn(Optional.of(firmware));
        }
    }

    private static BiosSettingTemplateUpdateRequest updateRequest(Map<String, String> attributes, Long... compatibleIds) {
        return new BiosSettingTemplateUpdateRequest("Rocky9 표준 v2", "개정", attributes, List.of(compatibleIds), VERSION);
    }

    @Test
    @DisplayName("수정: 값을 통째로 바꾸고 호환 펌웨어를 더한다. 메인보드와 기준 펌웨어는 그대로다")
    void update_replacesValuesAndCompatible() {
        BiosSettingTemplate template = savedTemplate();
        eligible(f33, f32);
        baseRegistry(f33, enumAttr("E1"), intAttr("I1"));
        sameBoard(f32);
        given(policy.mismatches(any(), any())).willReturn(List.of());

        service.update(1L, updateRequest(Map.of("I1", "500"), f32.getId()));

        assertThat(template.getName()).isEqualTo("Rocky9 표준 v2");
        // 편집 화면이 변경분 전체를 다시 모아 보낸다. 요청에 없는 E1 은 사라진다
        assertThat(template.getValues().size()).isEqualTo(1);
        assertThat(template.getValues().entries().get(BiosAttributeName.of("I1")).jsonValue()).isEqualTo(500L);
        assertThat(template.getBaseBios()).isSameAs(f33);
        assertThat(template.getBoardModel()).isSameAs(board);
        assertThat(template.getCompatibleFirmwares()).containsExactly(f32);
    }

    @Test
    @DisplayName("수정: 호환 목록을 비워 보내면 호환 펌웨어가 모두 빠진다")
    void update_removesCompatible() {
        BiosSettingTemplate template = savedTemplate(f32, f31);
        eligible(f33);
        baseRegistry(f33, enumAttr("E1"));

        service.update(1L, updateRequest(Map.of("E1", "OS Controls EPB")));

        assertThat(template.getCompatibleFirmwares()).isEmpty();
    }

    @Test
    @DisplayName("수정: 다른 템플릿과 이름이 겹치면 409")
    void update_duplicateNameOfOther_throws409() {
        savedTemplate();
        given(repository.existsByNameAndIdNot("Rocky9 표준 v2", 1L)).willReturn(true);

        assertThatThrownBy(() -> service.update(1L, updateRequest(Map.of("E1", "OS Controls EPB"))))
                .isInstanceOf(DuplicateBiosSettingTemplateNameException.class);
    }

    @Test
    @DisplayName("수정: 기준 펌웨어의 승인이 취소된 템플릿은 404 이고 사유에 다음에 할 일이 실린다")
    void update_baseUnusable_throws404() {
        savedTemplate();
        given(policy.eligibilityBlock(f33)).willReturn(Optional.of(BiosTemplateFirmwareBlock.NOT_APPROVED));

        assertThatThrownBy(() -> service.update(1L, updateRequest(Map.of("E1", "OS Controls EPB"))))
                .isInstanceOf(BiosCatalogNotFoundException.class)
                .hasMessage("기준 펌웨어가 승인되지 않은 상태라 수정할 수 없습니다. 기준 펌웨어를 승인하거나 다른 펌웨어를 기준으로 복제해야 합니다.");
        verify(registryResolver, never()).resolve(any());
    }

    @Test
    @DisplayName("수정: 다른 메인보드의 펌웨어를 호환으로 보내면 404")
    void update_firmwareOfOtherBoard_throws404() {
        savedTemplate();
        eligible(f33);
        baseRegistry(f33, enumAttr("E1"));
        given(biosRepository.findByIdAndBoardModel_Id(777L, BOARD_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(1L, updateRequest(Map.of("E1", "OS Controls EPB"), 777L)))
                .isInstanceOf(BiosNotFoundException.class);
    }

    @Test
    @DisplayName("수정: 기준 펌웨어를 호환으로 보내면 409")
    void update_baseAsCompatible_rejected() {
        savedTemplate();
        eligible(f33);
        baseRegistry(f33, enumAttr("E1"));
        sameBoard(f33);

        assertThatThrownBy(() -> service.update(1L, updateRequest(Map.of("E1", "OS Controls EPB"), f33.getId())))
                .isInstanceOf(BiosTemplateFirmwareRejectedException.class)
                .hasMessage("기준 펌웨어는 호환 펌웨어로 추가할 수 없습니다.");
    }

    @Test
    @DisplayName("수정: 승인되지 않은 펌웨어를 새로 호환으로 더하면 409")
    void update_addsUnapprovedFirmware_rejected() {
        BiosSettingTemplate template = savedTemplate();
        BoardBIOS f29 = firmware(34L, board, "F29");
        eligible(f33);
        baseRegistry(f33, enumAttr("E1"));
        sameBoard(f29);
        given(policy.eligibilityBlock(f29)).willReturn(Optional.of(BiosTemplateFirmwareBlock.NOT_APPROVED));

        assertThatThrownBy(() -> service.update(1L, updateRequest(Map.of("E1", "OS Controls EPB"), f29.getId())))
                .isInstanceOf(BiosTemplateFirmwareRejectedException.class)
                .hasMessage("BIOS 펌웨어 F29: 승인되지 않은 펌웨어는 고를 수 없습니다.");
        assertThat(template.getCompatibleFirmwares()).isEmpty();
    }

    @Test
    @DisplayName("수정: 이미 호환이던 펌웨어는 승인이 취소돼도 목록에 남고, 그 자료로는 대 보지 않는다")
    void update_keepsRevokedCompatibleWithoutJudging() {
        BiosSettingTemplate template = savedTemplate(f32);
        eligible(f33);
        baseRegistry(f33, enumAttr("E1"));
        sameBoard(f32);
        given(policy.eligibilityBlock(f32)).willReturn(Optional.of(BiosTemplateFirmwareBlock.NOT_APPROVED));

        service.update(1L, updateRequest(Map.of("E1", "OS Controls EPB"), f32.getId()));

        assertThat(template.getCompatibleFirmwares()).containsExactly(f32);
        verify(policy, never()).mismatches(any(), any());
    }

    @Test
    @DisplayName("수정: 값이 호환 펌웨어와 어긋나면 409 이고 값도 호환 목록도 바뀌지 않는다")
    void update_mismatchWithCompatible_rejected() {
        BiosSettingTemplate template = savedTemplate(f32);
        eligible(f33, f32);
        baseRegistry(f33, enumAttr("E1"), intAttr("I1"));
        sameBoard(f32);
        given(policy.mismatches(any(), any())).willReturn(List.of(new BiosStaleValue(
                BiosAttributeName.of("I1"), "500", BiosStaleKind.MISSING_ATTRIBUTE, List.of())));
        String reason = "호환 펌웨어(F32)와 맞지 않는 값이 있습니다. 값을 되돌리거나 그 펌웨어를 호환에서 제거해야 합니다.";
        given(policy.mismatchReason(f32)).willReturn(reason);

        assertThatThrownBy(() -> service.update(1L, updateRequest(Map.of("I1", "500"), f32.getId())))
                .isInstanceOf(BiosTemplateFirmwareRejectedException.class)
                .hasMessage(reason);
        assertThat(template.getName()).isEqualTo("Rocky9 표준");
        assertThat(template.getValues().entries()).containsOnlyKeys(BiosAttributeName.of("E1"));
    }

    @Test
    @DisplayName("수정과 삭제: 없는 id 는 404")
    void updateAndDelete_notFound() {
        given(repository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(99L, updateRequest(Map.of("E1", "OS Controls EPB"))))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);
        assertThatThrownBy(() -> service.delete(99L))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);
    }

    /* ─────────────────────────── 삭제 ─────────────────────────── */

    @Test
    @DisplayName("삭제: 막힌 템플릿은 정책이 준 사유로 409 이고 지우지 않는다")
    void delete_inUse_throws409() {
        given(deletePolicy.blockReason(1L)).willReturn(java.util.Optional.of("막는 사유"));

        assertThatThrownBy(() -> service.delete(1L))
                .isInstanceOf(BiosSettingTemplateInUseException.class).hasMessage("막는 사유");
        verify(repository, org.mockito.Mockito.never()).delete(any(BiosSettingTemplate.class));
    }

    @Test
    @DisplayName("삭제: 쓰이지 않는 템플릿은 지운다")
    void delete_removes() {
        BiosSettingTemplate template = savedTemplate();

        service.delete(1L);

        verify(repository).delete(template);
    }

    @Test
    @DisplayName("수정: 화면을 연 뒤 템플릿이 바뀌었으면(버전이 다르면) 409 이고 아무것도 바꾸지 않는다")
    void update_staleVersion_throws409() {
        BiosSettingTemplate template = savedTemplate(f32);
        ReflectionTestUtils.setField(template, "version", VERSION + 1); // 그 사이 승인 창이 호환 펌웨어를 더했다

        assertThatThrownBy(() -> service.update(1L, updateRequest(Map.of("E1", "BIOS Controls EPB"))))
                .isInstanceOf(BiosSettingTemplateStaleException.class)
                .hasMessage("이 템플릿이 그 사이 바뀌었습니다. 화면을 다시 열어야 합니다.");
        assertThat(template.getName()).isEqualTo("Rocky9 표준");
        assertThat(template.getCompatibleFirmwares()).containsExactly(f32);
    }
}
