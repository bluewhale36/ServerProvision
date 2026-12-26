package com.example.serverprovision.provisioning.setting.service.reference;

import com.example.serverprovision.provisioning.biossetting.BiosSettingTemplateUsageChecker;
import com.example.serverprovision.provisioning.biossetting.vo.TemplateReference;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** {@link BiosSettingTemplateUsageChecker} 의 정의서 쪽 구현. 정의서의 단계가 고른 템플릿을 본다. */
@Component
@RequiredArgsConstructor
public class SettingProcessTemplateUsageChecker implements BiosSettingTemplateUsageChecker {

    private final SettingDefinitionRepository settingDefinitionRepository;

    @Override
    public List<TemplateReference> referencesTo(Long templateId) {
        return settingDefinitionRepository.findAllReferencingTemplate(templateId).stream()
                .map(definition -> new TemplateReference(definition.getName(), definition.isDeleted()))
                .toList();
    }
}
