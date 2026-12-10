package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosTemplateFirmwareRejectedException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosTemplateFixtures.enumAttr;
import static com.example.serverprovision.support.BiosTemplateFixtures.menu;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 승인한 BIOS 펌웨어를 고른 템플릿의 호환 펌웨어로 더하는 판정. 대 보는 것은 승인하는 펌웨어 하나다.
 * 하나라도 거절되면 예외가 나가고, 그 예외가 승인까지 되돌린다는 것은 승인의 트랜잭션 테스트가 고정한다.
 */
class BiosTemplateCompatibilityAdderTest {

    private final BiosSettingTemplateRepository repository = mock(BiosSettingTemplateRepository.class);
    private final BiosRegistryResolver registryResolver = mock(BiosRegistryResolver.class);
    private final BiosTemplateCompatibilityAdder adder =
            new BiosTemplateCompatibilityAdder(repository, new BiosTemplateFirmwarePolicy(registryResolver));

    private final BoardModel board = board(5L, "MS73-HB1");
    private final BoardBIOS base = approvedFirmware(46L, board, "F46");
    private final BoardBIOS old = approvedFirmware(44L, board, "F44");
    private final BoardBIOS approved = approvedFirmware(47L, board, "F47");

    private BiosSettingTemplate template(long id, String name, String speedStep, BoardBIOS... compatible) {
        BiosSettingTemplate template = BiosSettingTemplate.builder().name(name).baseBios(base)
                .values(new BiosSettingValues(Map.of(BiosAttributeName.of("E1"), BiosAttributeValue.ofString(speedStep))))
                .build();
        ReflectionTestUtils.setField(template, "id", id);
        template.update(name, null, template.getValues(), List.of(compatible));
        return template;
    }

    /** 승인하는 펌웨어의 속성 JSON. E1 은 Enable 과 Disable 만 받는다. */
    private void approvedAccepts(String... options) {
        given(registryResolver.materialsOf(approved)).willReturn(Optional.of(ResolvedBiosRegistry.of(
                menu(enumAttr("E1", "SpeedStep", options[0], options)), BiosVersion.of("F47"), "채집")));
    }

    private void found(BiosSettingTemplate... templates) {
        given(repository.findAllByIdInOrderByIdAsc(any())).willReturn(List.of(templates));
    }

    @Test
    @DisplayName("더하기: 값이 맞는 템플릿에 승인한 펌웨어를 호환으로 더하고 더한 수를 돌려준다. 템플릿은 id 순으로 읽는다")
    void addsToMatchingTemplates() {
        approvedAccepts("Enable", "Disable");
        BiosSettingTemplate first = template(1L, "표준", "Disable");
        BiosSettingTemplate second = template(2L, "성능", "Enable", old);
        found(first, second);

        assertThat(adder.addCompatible(approved, List.of(2L, 1L, 2L))).isEqualTo(2);

        assertThat(first.getCompatibleFirmwares()).containsExactly(approved);
        assertThat(second.getCompatibleFirmwares()).containsExactly(old, approved);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(repository).findAllByIdInOrderByIdAsc(ids.capture());
        assertThat(ids.getValue()).containsExactly(1L, 2L);
    }

    @Test
    @DisplayName("건너뜀: 승인한 펌웨어가 이미 기준이거나 호환인 템플릿은 세지 않고 그대로 둔다")
    void skipsDeclared() {
        approvedAccepts("Enable", "Disable");
        BiosSettingTemplate already = template(1L, "표준", "Disable", approved);
        BiosSettingTemplate basedOnIt = BiosSettingTemplate.builder().name("기준").baseBios(approved)
                .values(new BiosSettingValues(Map.of(BiosAttributeName.of("E1"), BiosAttributeValue.ofString("Disable")))).build();
        ReflectionTestUtils.setField(basedOnIt, "id", 2L);
        found(already, basedOnIt);

        assertThat(adder.addCompatible(approved, List.of(1L, 2L))).isZero();
        assertThat(already.getCompatibleFirmwares()).containsExactly(approved);
        assertThat(basedOnIt.getCompatibleFirmwares()).isEmpty();
    }

    @Test
    @DisplayName("Q72: 이미 든 다른 호환 펌웨어와 값이 맞지 않아도, 승인한 펌웨어와 맞으면 더한다")
    void ignoresOtherCompatibleMismatch() {
        approvedAccepts("Enable", "Disable");
        // 예전 펌웨어 F44 의 자료는 열지 않는다. 열면 대역이 빈 값을 주므로 여기서 실패가 드러난다
        BiosSettingTemplate template = template(1L, "표준", "Disable", old);
        found(template);

        assertThat(adder.addCompatible(approved, List.of(1L))).isEqualTo(1);
        assertThat(template.getCompatibleFirmwares()).containsExactly(old, approved);
    }

    @Test
    @DisplayName("409: 창을 연 뒤 템플릿의 값이 승인한 펌웨어와 맞지 않게 바뀌었으면 거절하고 문장이 그 템플릿을 말한다")
    void rejectsChangedTemplate() {
        approvedAccepts("Enable", "Disable");
        BiosSettingTemplate fine = template(1L, "표준", "Disable");
        BiosSettingTemplate changed = template(2L, "성능", "Auto");
        found(fine, changed);

        assertThatThrownBy(() -> adder.addCompatible(approved, List.of(1L, 2L)))
                .isInstanceOf(BiosTemplateFirmwareRejectedException.class)
                .hasMessage("BIOS 세팅 템플릿(성능)의 값이 이 펌웨어와 맞지 않게 바뀌었습니다. 승인 창을 다시 열어야 합니다.");
        assertThat(changed.getCompatibleFirmwares()).isEmpty();
    }

    @Test
    @DisplayName("409: 승인한 펌웨어의 자료를 읽을 수 없으면 템플릿을 대 보지 못해 거절한다")
    void rejectsUnreadableMaterials() {
        given(registryResolver.materialsOf(approved)).willThrow(new BiosResourceLoadException("해석 실패"));
        found(template(1L, "표준", "Disable"));

        assertThatThrownBy(() -> adder.addCompatible(approved, List.of(1L)))
                .isInstanceOf(BiosTemplateFirmwareRejectedException.class)
                .hasMessageContaining("BIOS 자료를 읽을 수 없어 호환 펌웨어로 추가할 수 없습니다.");
    }

    @Test
    @DisplayName("404: 없는 템플릿과 다른 메인보드의 템플릿이 섞여 있으면 아무것도 더하지 않는다")
    void notFound() {
        approvedAccepts("Enable", "Disable");
        BiosSettingTemplate fine = template(1L, "표준", "Disable");
        found(fine);
        assertThatThrownBy(() -> adder.addCompatible(approved, List.of(1L, 9L)))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);

        BoardBIOS otherBase = approvedFirmware(31L, board(6L, "MS04-CE0"), "F31");
        BiosSettingTemplate otherBoard = BiosSettingTemplate.builder().name("다른 보드").baseBios(otherBase)
                .values(new BiosSettingValues(Map.of(BiosAttributeName.of("E1"), BiosAttributeValue.ofString("Disable")))).build();
        ReflectionTestUtils.setField(otherBoard, "id", 3L);
        found(fine, otherBoard);
        assertThatThrownBy(() -> adder.addCompatible(approved, List.of(1L, 3L)))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);

        assertThat(fine.getCompatibleFirmwares()).isEmpty();
    }
}
