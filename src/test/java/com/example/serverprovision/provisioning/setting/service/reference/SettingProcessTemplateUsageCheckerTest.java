package com.example.serverprovision.provisioning.setting.service.reference;

import com.example.serverprovision.provisioning.biossetting.vo.TemplateReference;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 템플릿을 고른 정의서를 삭제 사유의 재료로 옮기는 자리. */
class SettingProcessTemplateUsageCheckerTest {

    private final SettingDefinitionRepository repository = mock(SettingDefinitionRepository.class);
    private final SettingProcessTemplateUsageChecker checker = new SettingProcessTemplateUsageChecker(repository);

    @Test
    @DisplayName("이름과 휴지통 여부를 읽은 순서대로 옮기고, 하나라도 있으면 사용 중이다. 휴지통의 정의서만 있어도 같다")
    void references() {
        SettingDefinition live = SettingDefinition.builder().name("표준").build();
        SettingDefinition trashed = SettingDefinition.builder().name("옛것").build();
        trashed.softDelete();
        given(repository.findAllReferencingTemplate(1L)).willReturn(List.of(live, trashed));
        given(repository.findAllReferencingTemplate(2L)).willReturn(List.of(trashed));

        assertThat(checker.referencesTo(1L)).containsExactly(new TemplateReference("표준", false), new TemplateReference("옛것", true));
        assertThat(checker.isInUse(2L)).isTrue();
        assertThat(checker.isInUse(3L)).isFalse();
    }
}
