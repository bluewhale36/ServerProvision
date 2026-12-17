package com.example.serverprovision.provisioning.setting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosRegistryResolver;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.setting.dto.request.BiosTemplatePickerRequest;
import com.example.serverprovision.provisioning.setting.dto.response.BiosTemplatePickerResponse;
import com.example.serverprovision.provisioning.setting.enums.BiosTemplateTargetRelation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosTemplateFixtures.template;
import static com.example.serverprovision.support.BiosTemplateFixtures.values;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.BDDMockito.given;

/**
 * U12: 정의서 폼의 BIOS 세팅 템플릿 조회 창 줄. 지정 버전이면 선언하지 않은 줄을 막고(저장 가드와 같은 정책 메서드),
 * '최신 버전' 이면 지금 굽기 목표를 선언했는지 배지만 단다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosTemplatePickerServiceTest {

    @Mock BiosSettingTemplateRepository templateRepository;
    @Mock BoardModelRepository boardModelRepository;
    @Mock BiosRepository biosRepository;
    BiosTemplatePickerService service;

    private final BoardModel ms74 = board(6L, "MS74-HB0");
    private final BoardModel ms73 = board(7L, "MS73-HB1");
    private final BoardBIOS f32 = approvedFirmware(32L, ms74, "F32");
    private final BoardBIOS f33 = approvedFirmware(33L, ms74, "F33");
    private final BoardBIOS f47 = approvedFirmware(47L, ms73, "F47");
    private BiosSettingTemplate forF32;
    private BiosSettingTemplate forF33;
    private BiosSettingTemplate ms73Template;

    @BeforeEach
    void setUp() {
        service = new BiosTemplatePickerService(templateRepository, boardModelRepository, biosRepository,
                new BiosTemplateFirmwarePolicy(Mockito.mock(BiosRegistryResolver.class)));
        forF32 = template(1L, "MS74 F32", f32, values("TurboMode", "Disable"));
        forF33 = template(2L, "MS74 F33", f33, values("TurboMode", "Disable"), f32);
        ms73Template = template(3L, "MS73 표준", f47, values("TurboMode", "Disable"));
        given(boardModelRepository.findByIdAndIsDeletedFalse(6L)).willReturn(Optional.of(ms74));
        given(boardModelRepository.findByIdAndIsDeletedFalse(7L)).willReturn(Optional.of(ms73));
        given(templateRepository.findAllByBoardModel_IdOrderByNameAsc(6L)).willReturn(List.of(forF32, forF33));
        given(templateRepository.findAllByBoardModel_IdOrderByNameAsc(7L)).willReturn(List.of(ms73Template));
        // 순위 순. F33 이 위라 MS74 의 지금 굽기 목표다
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(6L)).willReturn(List.of(f33, f32));
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(7L)).willReturn(List.of(f47));
        given(biosRepository.findById(32L)).willReturn(Optional.of(f32));
    }

    @Test
    @DisplayName("보드 하나 + F32 지정: F32 를 선언하지 않은 줄은 '불일치' 로 막히고 사유가 붙는다. 선언한 줄은 '호환'")
    void pinned_blocksUndeclared() {
        BiosTemplatePickerResponse picker = service.find(new BiosTemplatePickerRequest(List.of(6L), 32L, null, null));

        assertThat(picker.pinnedVersion()).isEqualTo("F32");
        assertThat(picker.rows())
                .extracting(BiosTemplatePickerResponse.Row::name, BiosTemplatePickerResponse.Row::relation,
                        BiosTemplatePickerResponse.Row::blockReason)
                .containsExactly(
                        tuple("MS74 F32", BiosTemplateTargetRelation.PINNED_DECLARED, null),
                        tuple("MS74 F33", BiosTemplateTargetRelation.PINNED_DECLARED, null));

        given(templateRepository.findAllByBoardModel_IdOrderByNameAsc(6L))
                .willReturn(List.of(template(4L, "F33 전용", f33, values("TurboMode", "Disable"))));
        BiosTemplatePickerResponse.Row only = service.find(new BiosTemplatePickerRequest(List.of(6L), 32L, null, null)).rows().getFirst();
        assertThat(only.relation()).isEqualTo(BiosTemplateTargetRelation.PINNED_UNDECLARED);
        assertThat(only.selectable()).isFalse();
        assertThat(only.blockReason()).isEqualTo("지정한 BIOS 펌웨어(F32)를 기준이나 호환으로 두지 않은 템플릿입니다.");
    }

    @Test
    @DisplayName("'최신 버전': 막지 않고 지금 굽기 목표(F33)를 선언했는지만 배지로. 기준 · 호환 펌웨어에 '최신' 표지")
    void latest_badgesOnly() {
        BiosTemplatePickerResponse picker = service.find(new BiosTemplatePickerRequest(List.of(6L), null, null, null));

        assertThat(picker.pinnedVersion()).isNull();
        assertThat(picker.rows())
                .extracting(BiosTemplatePickerResponse.Row::name, BiosTemplatePickerResponse.Row::relation,
                        BiosTemplatePickerResponse.Row::selectable)
                .containsExactly(
                        tuple("MS74 F32", BiosTemplateTargetRelation.LATEST_UNDECLARED, true),
                        tuple("MS74 F33", BiosTemplateTargetRelation.LATEST_DECLARED, true));
        BiosTemplatePickerResponse.Row forF33Row = picker.rows().get(1);
        assertThat(forF33Row.baseFirmware().badges()).extracting(BiosTemplateFirmwareResponse.Badge::label).contains("최신");
        assertThat(forF33Row.compatibleFirmwares()).extracting(BiosTemplateFirmwareResponse::version).containsExactly("F32");
        assertThat(forF33Row.firmwareIds()).containsExactly(33L, 32L);
    }

    @Test
    @DisplayName("굽을 펌웨어가 없는 보드는 '-', 보드 둘이면 지정은 뜻이 없다")
    void noTarget_andMultiBoardIgnoresPin() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(7L)).willReturn(List.of());

        BiosTemplatePickerResponse picker = service.find(new BiosTemplatePickerRequest(List.of(6L, 7L), 32L, null, null));

        assertThat(picker.pinnedVersion()).isNull();
        assertThat(picker.boards()).extracting(BiosTemplatePickerResponse.BoardChip::name).containsExactly("MS74-HB0", "MS73-HB1");
        assertThat(picker.rows()).extracting(BiosTemplatePickerResponse.Row::name, BiosTemplatePickerResponse.Row::relation)
                .containsExactly(
                        tuple("MS74 F32", BiosTemplateTargetRelation.LATEST_UNDECLARED),
                        tuple("MS74 F33", BiosTemplateTargetRelation.LATEST_DECLARED),
                        tuple("MS73 표준", BiosTemplateTargetRelation.NO_TARGET));
    }

    @Test
    @DisplayName("검색어와 메인보드 칩으로 좁힌다. 고른 보드 밖의 보드는 칩에도 줄에도 없다")
    void filtersByNameAndChip() {
        BiosTemplatePickerResponse byChip = service.find(new BiosTemplatePickerRequest(List.of(6L, 7L), null, null, Set.of(7L)));
        assertThat(byChip.rows()).extracting(BiosTemplatePickerResponse.Row::name).containsExactly("MS73 표준");
        assertThat(byChip.boards()).hasSize(2);

        BiosTemplatePickerResponse byName = service.find(new BiosTemplatePickerRequest(List.of(6L), null, "f33", null));
        assertThat(byName.rows()).extracting(BiosTemplatePickerResponse.Row::name).containsExactly("MS74 F33");
    }
}
