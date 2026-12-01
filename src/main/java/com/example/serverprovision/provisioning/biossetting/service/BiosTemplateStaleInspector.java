package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 정의서를 서버에 붙이기 전에 그 정의서의 BIOS 템플릿(서버 보드 것)이 BIOS 펌웨어의 속성 JSON 과 맞는지 묻는다.
 * 판정은 {@link BiosSettingTemplate#staleAgainst} 가 하고, 여기는 정의서와 템플릿, 고른 자료를 잇기만 한다.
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
     * @param expected 그 할당이 끝났을 때 서버가 돌릴 BIOS 펌웨어({@code ExpectedBiosFirmware} 가 정한다).
     *                 펌웨어 판정이 파일과 마커를 읽으므로 BIOS 템플릿이 있을 때만 계산한다
     */
    @Transactional(readOnly = true)
    public String reasonFor(Long definitionId, Long boardModelId, Supplier<Optional<BoardBIOS>> expected) {
        List<BiosSettingTemplate> ofBoard = templatesOfBoard(definitionId, boardModelId);
        if (ofBoard.isEmpty()) {
            return null;
        }
        // 대조할 자료가 없으면 여기서 막지 않는다. 승인된 펌웨어가 없는 보드가 그렇고, 그 보드의 편집 화면은 404 로 막힌다.
        return resolver.find(ofBoard.getFirst().getBoardModel(), expected.get())
                .map(resolved -> firstStaleReason(ofBoard, resolved))
                .orElse(null);
    }

    private static String firstStaleReason(List<BiosSettingTemplate> templates, ResolvedBiosRegistry resolved) {
        for (BiosSettingTemplate template : templates) {
            List<BiosStaleValue> stale = template.staleAgainst(resolved.registry());
            if (!stale.isEmpty()) {
                return "BIOS 템플릿 '" + template.getName() + "' 의 값이 BIOS 펌웨어의 속성 JSON(" + resolved.reasonLabel()
                        + ")과 어긋납니다: " + String.join(" / ", stale.stream().map(BiosStaleValue::message).toList());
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
