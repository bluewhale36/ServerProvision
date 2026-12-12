package com.example.serverprovision.provisioning.usage;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse;
import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse.Row;
import com.example.serverprovision.management.bios.dto.response.BiosRevokeDependentsResponse;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosApprovalTemplateRelation;
import com.example.serverprovision.management.bios.enums.BiosFirmwareDesignatedUse;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosRegistryResolver;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosTemplateFixtures.enumAttr;
import static com.example.serverprovision.support.BiosTemplateFixtures.menu;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 승인 창의 템플릿 줄과 승인 취소 창이 세는 것. 값의 판정은 실제 {@link BiosTemplateFirmwarePolicy} 를 거친다.
 * 승인 때의 호환 추가가 같은 판정을 부르므로, 여기서 고를 수 있다고 본 템플릿은 서버가 더해 준다.
 */
class BiosApprovalImpactServiceTest {

    private final BiosSettingTemplateRepository templateRepository = mock(BiosSettingTemplateRepository.class);
    private final SettingDefinitionRepository definitionRepository = mock(SettingDefinitionRepository.class);
    private final BiosRegistryResolver registryResolver = mock(BiosRegistryResolver.class);
    private final ResourceUsageQuery usageQuery = mock(ResourceUsageQuery.class);
    private final BiosApprovalImpactService service = new BiosApprovalImpactService(templateRepository, definitionRepository,
            new BiosTemplateFirmwarePolicy(registryResolver), usageQuery);

    private final BoardModel board = board(5L, "MS73-HB1");
    private final BoardBIOS f46 = approvedFirmware(46L, board, "F46");
    private final BoardBIOS f44 = approvedFirmware(44L, board, "F44");
    private final BoardBIOS f47 = firmware(47L, board, "F47");

    @BeforeEach
    void setUp() {
        given(registryResolver.hasMaterials(any())).willReturn(true);
        usage(ResourceUsageLevel.NONE);
    }

    private BiosSettingTemplate template(long id, String name, BoardBIOS base, String speedStep, BoardBIOS... compatible) {
        BiosSettingTemplate template = BiosSettingTemplate.builder().name(name).baseBios(base)
                .values(new BiosSettingValues(Map.of(BiosAttributeName.of("E1"), BiosAttributeValue.ofString(speedStep))))
                .build();
        ReflectionTestUtils.setField(template, "id", id);
        template.update(name, null, template.getValues(), List.of(compatible));
        return template;
    }

    private void templates(BiosSettingTemplate... templates) {
        given(templateRepository.findAllByBoardModel_IdOrderByNameAsc(5L)).willReturn(List.of(templates));
    }

    private void accepts(BoardBIOS firmware, String... options) {
        given(registryResolver.materialsOf(firmware)).willReturn(Optional.of(ResolvedBiosRegistry.of(
                menu(enumAttr("E1", "SpeedStep", options[0], options)), BiosVersion.of(firmware.getVersion()), "채집")));
    }

    private void definitions(Object[]... rows) {
        given(definitionRepository.countDefinitionsReferencingTemplates(any())).willReturn(List.of(rows));
    }

    private void usage(ResourceUsageLevel level) {
        given(usageQuery.levelsOf(any())).willAnswer(call -> Map.of(
                new ResourceKey(ResourceType.BIOS_BUNDLE, 47L), level, new ResourceKey(ResourceType.BIOS_BUNDLE, 46L), level));
    }

    @Test
    @DisplayName("승인 창의 줄: 더할 수 있음, 맞지 않음, 이미 호환, 기준 순이고 같은 무리는 읽은 순서(이름 순)다. 정의서 수와 복제 화면이 실린다")
    void templateRows() {
        accepts(f47, "Enable", "Disable");
        templates(
                template(1L, "가 기준", f47, "Disable"),
                template(2L, "나 맞지 않음", f46, "Auto"),
                template(3L, "다 이미 호환", f46, "Disable", f47),
                template(4L, "라 맞음", f46, "Disable"),
                template(5L, "마 맞음", f46, "Enable"));
        definitions(new Object[]{2L, 1L}, new Object[]{4L, 3L});

        BiosApprovalTemplateImpactResponse impact = service.templatesFor(f47);

        assertThat(impact.materialsReadable()).isTrue();
        assertThat(impact.rows()).extracting(Row::name, Row::relation, Row::mismatchCount, Row::definitionCount)
                .containsExactly(
                        tuple("라 맞음", BiosApprovalTemplateRelation.ADDABLE, 0, 3L),
                        tuple("마 맞음", BiosApprovalTemplateRelation.ADDABLE, 0, 0L),
                        tuple("나 맞지 않음", BiosApprovalTemplateRelation.MISMATCHED, 1, 1L),
                        tuple("다 이미 호환", BiosApprovalTemplateRelation.COMPATIBLE, 0, 0L),
                        tuple("가 기준", BiosApprovalTemplateRelation.BASE, 0, 0L));
        assertThat(impact.rows().get(2).copyUrl()).isEqualTo("/provisioning/bios-setting/2/copy");
        assertThat(impact.hasMismatched()).isTrue();
    }

    @Test
    @DisplayName("U10 Q7: 더할 수 있는 템플릿 둘이 한 정의서에 함께 있으면 둘 다 미리 고르지 않고 겹치는 정의서 수를 싣는다. 다른 정의서만 쓰는 템플릿은 미리 고른다")
    void overlappingTemplatesAreNotPreselected() {
        accepts(f47, "Enable", "Disable");
        templates(
                template(4L, "라 맞음", f46, "Disable"),
                template(5L, "마 맞음", f46, "Enable"),
                template(6L, "바 맞음", f44, "Disable"));
        definitions();
        // 정의서 10 은 '라' 와 '마' 를 함께 쓴다. 정의서 11 은 '바' 만 쓴다.
        given(definitionRepository.findDefinitionTemplatePairs(List.of(4L, 5L, 6L))).willReturn(List.of(
                new Object[]{10L, 4L}, new Object[]{10L, 5L}, new Object[]{11L, 6L}));

        List<Row> rows = service.templatesFor(f47).rows();

        assertThat(rows).extracting(Row::name, Row::addable, Row::overlapDefinitionCount, Row::preselected).containsExactly(
                tuple("라 맞음", true, 1L, false),
                tuple("마 맞음", true, 1L, false),
                tuple("바 맞음", true, 0L, true));
    }

    @Test
    @DisplayName("다시 승인하는 펌웨어: 이미 호환이거나 기준인 줄도 값을 대 본다. 맞지 않으면 그 수가 실린다")
    void declaredRowsAreCompared() {
        accepts(f47, "Enable");
        templates(template(1L, "이미 호환", f46, "Disable", f47), template(2L, "기준", f47, "Disable"));
        definitions();

        List<Row> rows = service.templatesFor(f47).rows();

        assertThat(rows).extracting(Row::relation, Row::mismatchCount, Row::declaredButMismatched).containsExactly(
                tuple(BiosApprovalTemplateRelation.COMPATIBLE, 1, true),
                tuple(BiosApprovalTemplateRelation.BASE, 1, true));
    }

    @Test
    @DisplayName("Q72: 이미 든 다른 호환 펌웨어 가운데 값이 맞지 않는 것의 버전을 싣는다. 고를 수 있는지는 승인하는 펌웨어만으로 정한다")
    void mismatchedCompatibleVersions() {
        accepts(f47, "Enable", "Disable");
        accepts(f44, "Enable");
        BoardBIOS revoked = approvedFirmware(43L, board, "F43");
        revoked.revokeApproval("root", AT);
        templates(template(1L, "표준", f46, "Disable", f44, revoked), template(2L, "성능", f46, "Disable", f44));
        definitions();

        List<Row> rows = service.templatesFor(f47).rows();

        assertThat(rows).extracting(Row::relation, Row::mismatchedCompatibleVersions).containsExactly(
                tuple(BiosApprovalTemplateRelation.ADDABLE, List.of("F44")),
                tuple(BiosApprovalTemplateRelation.ADDABLE, List.of("F44")));
        // 두 템플릿이 같은 호환 펌웨어를 두어도 그 자료는 한 번만 연다. 승인이 취소된 호환 펌웨어는 열지 않는다
        verify(registryResolver, times(1)).materialsOf(f44);
        verify(registryResolver, never()).materialsOf(revoked);
    }

    @Test
    @DisplayName("승인하는 펌웨어의 자료를 읽을 수 없으면 선언이 없는 줄은 판정하지 않은 줄이 된다. 예외를 내지 않는다")
    void unreadableMaterials() {
        given(registryResolver.materialsOf(f47)).willThrow(new BiosResourceLoadException("해석 실패"));
        templates(template(1L, "표준", f46, "Disable"), template(2L, "이미 호환", f46, "Disable", f47));
        definitions();

        BiosApprovalTemplateImpactResponse impact = service.templatesFor(f47);

        assertThat(impact.materialsReadable()).isFalse();
        assertThat(impact.rows()).extracting(Row::relation, Row::mismatchCount).containsExactly(
                tuple(BiosApprovalTemplateRelation.UNJUDGED, 0), tuple(BiosApprovalTemplateRelation.COMPATIBLE, 0));
        assertThat(impact.rows()).noneMatch(Row::addable);
    }

    @Test
    @DisplayName("템플릿이 없는 메인보드: 줄이 없고 정의서 수를 묻지 않는다")
    void noTemplates() {
        accepts(f47, "Enable");
        templates();

        assertThat(service.templatesFor(f47).rows()).isEmpty();
        verify(definitionRepository, never()).countDefinitionsReferencingTemplates(any());
    }

    @Test
    @DisplayName("승인 취소: 기준 · 호환 템플릿 수, 새로 막히는 템플릿 수, 그리고 다음 목표를 선언한 템플릿이 없는 정의서 수를 센다(U10)")
    void revokeDependents() {
        templates(
                template(1L, "다음도 둠", f46, "Disable", f47, f44),
                template(2L, "이 펌웨어만", f46, "Disable", f47),
                template(3L, "이 펌웨어가 기준", f47, "Disable"),
                template(4L, "둘 다 없음", f46, "Disable"));
        // 정의서 10 · 11 은 '이 펌웨어만' 템플릿, 12 는 '이 펌웨어가 기준' 템플릿을 쓴다. 13 은 '이 펌웨어만' 과 '다음도 둠' 을 함께 써서
        // 다음 목표(F44)를 선언한 템플릿이 있으므로 막히지 않는다(U10: 정의서는 목표를 선언한 템플릿을 쓴다).
        given(definitionRepository.findDefinitionTemplatePairs(List.of(1L, 2L, 3L, 4L))).willReturn(List.of(
                new Object[]{10L, 2L}, new Object[]{11L, 2L}, new Object[]{12L, 3L},
                new Object[]{13L, 2L}, new Object[]{13L, 1L}));

        BiosRevokeDependentsResponse dependents = service.dependentsOf(f47, Optional.of(f44));

        assertThat(dependents.baseTemplates()).isEqualTo(1);
        assertThat(dependents.compatibleTemplates()).isEqualTo(2);
        assertThat(dependents.newlyBlockedTemplates()).isEqualTo(2);
        assertThat(dependents.newlyBlockedDefinitions()).isEqualTo(3L);
        assertThat(dependents.designatedUse()).isEqualTo(BiosFirmwareDesignatedUse.NONE);
    }

    @Test
    @DisplayName("승인 취소: 굽기 목표가 내려가지 않으면 새로 막히는 템플릿을 세지 않는다. 사용 깊이는 펌웨어 관리 쪽의 꼴로 옮긴다")
    void revokeWithoutNextTarget() {
        templates(template(2L, "이 펌웨어만", f46, "Disable", f47));
        usage(ResourceUsageLevel.RUNNING);

        BiosRevokeDependentsResponse dependents = service.dependentsOf(f47, Optional.empty());

        assertThat(dependents.newlyBlockedTemplates()).isZero();
        assertThat(dependents.newlyBlockedDefinitions()).isZero();
        assertThat(dependents.designatedUse()).isEqualTo(BiosFirmwareDesignatedUse.RUNNING);
        verify(definitionRepository, never()).countDefinitionsReferencingTemplates(any());

        usage(ResourceUsageLevel.DEFINED);
        assertThat(service.dependentsOf(f47, Optional.empty()).designatedUse()).isEqualTo(BiosFirmwareDesignatedUse.DEFINED);
        usage(ResourceUsageLevel.ASSIGNED);
        assertThat(service.dependentsOf(f47, Optional.empty()).designatedUse()).isEqualTo(BiosFirmwareDesignatedUse.ASSIGNED);
    }
}
