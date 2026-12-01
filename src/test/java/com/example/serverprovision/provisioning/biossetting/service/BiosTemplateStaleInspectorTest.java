package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 정의서의 BIOS 템플릿 가운데 서버 보드의 것을 판정 펌웨어의 속성 JSON 과 대조한다. 문구는 할당 버튼의 사유이자 409 본문이고,
 * 판정 펌웨어를 몰라 굽기 목표 펌웨어로 대신했으면 그 사실을 밝힌다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosTemplateStaleInspectorTest {

    @Mock SettingDefinitionRepository definitionRepository;
    @Mock BiosSettingTemplateRepository templateRepository;
    @Mock BiosRegistryResolver resolver;
    @InjectMocks BiosTemplateStaleInspector inspector;

    private final BoardModel md72 = board(5L, "MD72-HB3");
    private final BoardBIOS f44 = approvedFirmware(7L, md72, "F44");

    private static BiosSettingTemplate template(String name, BoardModel board, String value) {
        return BiosSettingTemplate.builder().name(name).boardModel(board)
                .values(new BiosSettingValues(Map.of(BiosAttributeName.of("Whitley0000"), BiosAttributeValue.ofString(value))))
                .build();
    }

    private static ResolvedBiosRegistry resolved(String firmwareVersion, boolean substituted) {
        BiosAttribute attr = new BiosAttribute(BiosAttributeName.of("Whitley0000"), BiosAttributeType.ENUMERATION,
                "SpeedStep", null, null, false, false, "Enable",
                List.of(new BiosEnumOption("Disable", "Disable"), new BiosEnumOption("Enable", "Enable")), null, null);
        BiosSetupMenu menu = new BiosSetupMenu("MD72-HB3", List.of(), Map.of(), Map.of(attr.name(), attr), List.of());
        ResolvedBiosRegistry resolved = ResolvedBiosRegistry.of(menu, BiosVersion.of(firmwareVersion), "2026-11-30 업로드");
        return substituted ? resolved.asSubstitute() : resolved;
    }

    private void definitionWithTemplates(long... ids) {
        SettingProcess process = mock(SettingProcess.class);
        given(process.getTemplateRefs()).willReturn(new LinkedHashSet<>(Arrays.stream(ids).boxed().toList()));
        SettingDefinition definition = mock(SettingDefinition.class);
        given(definition.getProcesses()).willReturn(List.of(process));
        given(definitionRepository.findById(7L)).willReturn(Optional.of(definition));
    }

    @Test
    @DisplayName("서버 보드의 템플릿 값이 판정 펌웨어의 허용값 밖이면 차단 문구를 낸다: 템플릿 이름, 펌웨어와 출처, 어긋난 속성")
    void stale_returnsReason() {
        definitionWithTemplates(5L, 1L);
        given(templateRepository.findAllById(any())).willReturn(List.of(
                template("MD72-HB3 공장 표준 세팅", md72, "Disabled"),
                template("MS03 표준", board(1L, "MS03-CE0"), "Disabled")));   // 다른 보드의 템플릿은 대조하지 않는다
        given(resolver.find(md72, Optional.of(f44))).willReturn(Optional.of(resolved("F44", false)));

        String reason = inspector.reasonFor(7L, 5L, () -> Optional.of(f44));

        assertThat(reason).isEqualTo("BIOS 템플릿 'MD72-HB3 공장 표준 세팅' 의 값이 BIOS 펌웨어의 속성 JSON(F44, 2026-11-30 업로드)"
                + "과 어긋납니다: Whitley0000 = Disabled(허용 값: Disable, Enable)");
    }

    @Test
    @DisplayName("판정 펌웨어를 몰라 굽기 목표 펌웨어로 대조했으면 사유에 그 기준을 밝힌다")
    void stale_againstSubstitute_namesBasis() {
        definitionWithTemplates(5L);
        given(templateRepository.findAllById(any())).willReturn(List.of(template("T", md72, "Disabled")));
        given(resolver.find(md72, Optional.empty())).willReturn(Optional.of(resolved("F44", true)));

        assertThat(inspector.reasonFor(7L, 5L, Optional::empty))
                .startsWith("BIOS 템플릿 'T' 의 값이 BIOS 펌웨어의 속성 JSON(판정할 펌웨어를 알 수 없어 최신 승인 펌웨어 F44 기준)과 어긋납니다");
    }

    @Test
    @DisplayName("막지 않는 경우는 모두 null 이다: 값이 맞음, 보드 미확정, 그 보드의 템플릿 없음, 대조할 자료 없음")
    void notStale_isNull() {
        definitionWithTemplates(5L);
        given(templateRepository.findAllById(any())).willReturn(List.of(template("T", md72, "Disable")));
        given(resolver.find(md72, Optional.of(f44))).willReturn(Optional.of(resolved("F44", false)));

        assertThat(inspector.reasonFor(7L, null, () -> Optional.of(f44))).isNull();   // 보드 미확정
        assertThat(inspector.reasonFor(7L, 9L, () -> Optional.of(f44))).isNull();     // 보드 9 의 템플릿이 없다
        verify(resolver, never()).find(any(), any());

        assertThat(inspector.reasonFor(7L, 5L, () -> Optional.of(f44))).isNull();     // 값이 맞다

        given(resolver.find(md72, Optional.empty())).willReturn(Optional.empty());     // 승인된 펌웨어가 없는 보드
        assertThat(inspector.reasonFor(7L, 5L, Optional::empty)).isNull();
    }

    @Test
    @DisplayName("판정 펌웨어는 그 보드의 템플릿이 있을 때만 계산한다(펌웨어 판정이 파일과 마커를 읽는다)")
    void expected_isComputedLazily() {
        definitionWithTemplates(5L);
        given(templateRepository.findAllById(any())).willReturn(List.of());
        AtomicInteger computed = new AtomicInteger();
        Supplier<Optional<BoardBIOS>> expected = () -> {
            computed.incrementAndGet();
            return Optional.of(f44);
        };

        assertThat(inspector.reasonFor(7L, 5L, expected)).isNull();
        assertThat(computed).hasValue(0);
    }
}
