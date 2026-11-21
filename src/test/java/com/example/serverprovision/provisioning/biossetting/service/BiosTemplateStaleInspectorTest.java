package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.enums.BiosRegistrySource;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersionTarget;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * E3-3 R5 · S23-2-1 D12 — 정의서 → 서버 보드의 BIOS 템플릿 → 판정 버전으로 해석한 레지스트리 대조. 문구는 할당 tooltip 이자
 * 409 사유이고, 다른 버전으로 대신했으면 무엇을 기준으로 대조했는지 밝힌다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosTemplateStaleInspectorTest {

    @Mock SettingDefinitionRepository definitionRepository;
    @Mock BiosSettingTemplateRepository templateRepository;
    @Mock BiosRegistryResolver resolver;
    @InjectMocks BiosTemplateStaleInspector inspector;

    private static final BiosVersionTarget F44 = BiosVersionTarget.expected(BiosVersion.of("F44"));

    private static BoardModel board(long id) {
        BoardModel b = mock(BoardModel.class);
        given(b.getId()).willReturn(id);
        return b;
    }

    private static BiosSettingTemplate template(String name, BoardModel board, String value) {
        return BiosSettingTemplate.builder().name(name).boardModel(board)
                .values(new BiosSettingValues(Map.of(BiosAttributeName.of("Whitley0000"), BiosAttributeValue.ofString(value))))
                .build();
    }

    private static ResolvedBiosRegistry resolved(String registryVersion, BiosVersionTarget target, BiosRegistrySource source) {
        BiosAttribute attr = new BiosAttribute(BiosAttributeName.of("Whitley0000"), BiosAttributeType.ENUMERATION,
                "SpeedStep", null, null, false, false, "Enable",
                List.of(new BiosEnumOption("Disable", "Disable"), new BiosEnumOption("Enable", "Enable")), null, null);
        BiosSetupMenu menu = new BiosSetupMenu("MD72-HB3", List.of(), Map.of(), Map.of(attr.name(), attr), List.of());
        return new ResolvedBiosRegistry(menu, source, target, BiosVersion.of(registryVersion),
                "2026-08-27 채집, 192.168.1.130", BiosVersion.of(registryVersion));
    }

    private void definitionWithTemplates(long... ids) {
        SettingProcess process = mock(SettingProcess.class);
        given(process.getTemplateRefs()).willReturn(new java.util.LinkedHashSet<>(
                java.util.Arrays.stream(ids).boxed().toList()));
        SettingDefinition definition = mock(SettingDefinition.class);
        given(definition.getProcesses()).willReturn(List.of(process));
        given(definitionRepository.findById(7L)).willReturn(Optional.of(definition));
    }

    @Test
    @DisplayName("서버 보드의 템플릿 값이 판정 버전 레지스트리의 허용 밖이면 차단 문구 — 템플릿명 · 레지스트리 · 어긋난 속성")
    void stale_returnsReason() {
        BoardModel md72 = board(5L);
        BoardModel ms03 = board(1L);
        definitionWithTemplates(5L, 1L);
        given(templateRepository.findAllById(any())).willReturn(List.of(
                template("MD72-HB3 공장 표준 세팅", md72, "Disabled"),
                template("MS03 표준", ms03, "Disabled")));   // 다른 보드 — 대조 대상 아님
        given(resolver.available(md72)).willReturn(true);
        given(resolver.resolve(md72, F44)).willReturn(resolved("F44", F44, BiosRegistrySource.TARGET));

        String reason = inspector.reasonFor(7L, 5L, () -> F44);

        assertThat(reason).isEqualTo("BIOS 템플릿 'MD72-HB3 공장 표준 세팅' 의 값이 보드 레지스트리(F44, 2026-08-27 채집, 192.168.1.130)"
                + "와 어긋납니다: Whitley0000 = Disabled(허용 값: Disable, Enable)");
    }

    @Test
    @DisplayName("판정 버전 자료가 없어 다른 버전으로 대조했으면 사유에 \"목표 F31 자료 없음, F44 기준\"")
    void stale_againstFallback_namesBasis() {
        BoardModel md72 = board(5L);
        definitionWithTemplates(5L);
        BiosVersionTarget f31 = BiosVersionTarget.expected(BiosVersion.of("F31"));
        given(templateRepository.findAllById(any())).willReturn(List.of(template("T", md72, "Disabled")));
        given(resolver.available(md72)).willReturn(true);
        given(resolver.resolve(md72, f31)).willReturn(resolved("F44", f31, BiosRegistrySource.FALLBACK));

        assertThat(inspector.reasonFor(7L, 5L, () -> f31))
                .startsWith("BIOS 템플릿 'T' 의 값이 보드 레지스트리(목표 F31 자료 없음, F44 기준)와 어긋납니다");
    }

    @Test
    @DisplayName("정합 · 보드 미확정 · 그 보드의 템플릿 없음 · 자료 없는 보드 — 전부 null(막지 않는다)")
    void notStale_isNull() {
        BoardModel md72 = board(5L);
        definitionWithTemplates(5L);
        given(templateRepository.findAllById(any())).willReturn(List.of(template("T", md72, "Disable")));
        given(resolver.available(md72)).willReturn(true);
        given(resolver.resolve(md72, F44)).willReturn(resolved("F44", F44, BiosRegistrySource.TARGET));

        assertThat(inspector.reasonFor(7L, null, () -> F44)).isNull();   // 보드 미확정
        assertThat(inspector.reasonFor(7L, 9L, () -> F44)).isNull();     // 보드 9 의 템플릿이 없다
        verify(resolver, never()).resolve(any(), any());

        assertThat(inspector.reasonFor(7L, 5L, () -> F44)).isNull();     // 정합

        given(resolver.available(md72)).willReturn(false);                // 자료 없는 보드(구멍 A 소멸: 500 이 아니라 null)
        assertThat(inspector.reasonFor(7L, 5L, () -> F44)).isNull();
    }

    @Test
    @DisplayName("판정 버전은 그 보드의 템플릿이 있을 때만 계산한다(펌웨어 판정이 파일 · 마커를 읽는다)")
    void target_isComputedLazily() {
        definitionWithTemplates(5L);
        given(templateRepository.findAllById(any())).willReturn(List.of());
        AtomicInteger computed = new AtomicInteger();
        Supplier<BiosVersionTarget> target = () -> {
            computed.incrementAndGet();
            return F44;
        };

        assertThat(inspector.reasonFor(7L, 5L, target)).isNull();
        assertThat(computed).hasValue(0);
    }
}
