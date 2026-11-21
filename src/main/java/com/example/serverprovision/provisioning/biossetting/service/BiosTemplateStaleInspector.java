package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersionTarget;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 정의서를 서버에 붙이기 전에 그 정의서의 BIOS 템플릿(서버 보드 것)이 보드 레지스트리와 정합한지 묻는 자리(E3-3 R5).
 * 판정은 {@link BiosSettingTemplate#staleAgainst} 가 하고, 여기는 정의서 → 템플릿 → 해석된 레지스트리를 잇기만 한다.
 * 문구는 {@code AssignmentBlockKind.TEMPLATE_STALE} 의 화면 tooltip 이자 서버 409 사유다.
 */
@Component
@RequiredArgsConstructor
public class BiosTemplateStaleInspector {

    private final SettingDefinitionRepository definitionRepository;
    private final BiosSettingTemplateRepository templateRepository;
    private final BiosRegistryResolver resolver;

    /**
     * 어긋난 템플릿이 있으면 차단 문구, 없으면(보드 미확정 · 템플릿 없음 · 자료 없음 · 정합) {@code null}.
     *
     * @param target 그 할당이 끝났을 때 서버가 돌릴 BIOS 버전(S23-2-1 D12, {@code ExpectedBiosVersion} 이 정한다).
     *               펌웨어 판정이 파일 · 마커를 읽으므로 BIOS 템플릿이 있을 때만 계산한다
     */
    @Transactional(readOnly = true)
    public String reasonFor(Long definitionId, Long boardModelId, Supplier<BiosVersionTarget> target) {
        List<BiosSettingTemplate> ofBoard = templatesOfBoard(definitionId, boardModelId);
        if (ofBoard.isEmpty() || !resolver.available(ofBoard.getFirst().getBoardModel())) {
            return null;   // 자료 없는 보드 — 대조할 정본이 없으니 여기서 막지 않는다(편집기는 404 로 막힌다)
        }
        ResolvedBiosRegistry resolved = resolver.resolve(ofBoard.getFirst().getBoardModel(), target.get());
        for (BiosSettingTemplate template : ofBoard) {
            List<BiosStaleValue> stale = template.staleAgainst(resolved.registry());
            if (!stale.isEmpty()) {
                return "BIOS 템플릿 '" + template.getName() + "' 의 값이 보드 레지스트리(" + resolved.reasonLabel()
                        + ")와 어긋납니다: " + String.join(" / ", stale.stream().map(BiosStaleValue::message).toList());
            }
        }
        return null;
    }

    private List<BiosSettingTemplate> templatesOfBoard(Long definitionId, Long boardModelId) {
        if (definitionId == null || boardModelId == null) {
            return List.of();
        }
        SettingDefinition definition = definitionRepository.findById(definitionId).orElse(null);
        if (definition == null) {
            return List.of();
        }
        List<Long> templateIds = definition.getProcesses().stream()
                .map(SettingProcess::getTemplateRefs)
                .flatMap(java.util.Collection::stream)
                .distinct()
                .toList();
        return templateRepository.findAllById(templateIds).stream()
                .filter(t -> Objects.equals(t.getBoardModel().getId(), boardModelId))
                .toList();
    }
}
