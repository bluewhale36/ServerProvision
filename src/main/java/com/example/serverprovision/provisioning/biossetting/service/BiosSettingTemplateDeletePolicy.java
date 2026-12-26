package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.lifecycle.RunningResources;
import com.example.serverprovision.global.util.NameSummary;
import com.example.serverprovision.provisioning.biossetting.BiosSettingTemplateRunningUseProbe;
import com.example.serverprovision.provisioning.biossetting.BiosSettingTemplateUsageChecker;
import com.example.serverprovision.provisioning.biossetting.vo.TemplateReference;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** BIOS 세팅 템플릿의 삭제를 막는 사유. 상세 화면의 비활성과 서버의 가드가 이 답을 함께 쓴다. */
@Component
@RequiredArgsConstructor
public class BiosSettingTemplateDeletePolicy {

    private static final String USED_BY_DEFINITION = "정의서에서 사용 중인 템플릿은 삭제할 수 없습니다. 정의서: ";
    private static final int NAMED_DEFINITIONS = 2;

    private final BiosSettingTemplateUsageChecker usageChecker;
    private final BiosSettingTemplateRunningUseProbe runningUseProbe;

    /** 진행이 끝나도 정의서의 참조는 남으므로 정의서 쪽을 먼저 말한다. */
    public Optional<String> blockReason(Long templateId) {
        List<TemplateReference> definitions = usageChecker.referencesTo(templateId);
        if (!definitions.isEmpty()) {
            return Optional.of(usedBy(definitions));
        }
        return runningUseProbe.isUsedByRunningServer(templateId)
                ? Optional.of(RunningResources.blockReason("이 템플릿을"))
                : Optional.empty();
    }

    /** 이름은 문장 끝에 둔다. 한글과 영문, 숫자로 끝나는 이름이 섞여 뒤에 조사를 붙이면 띄어쓰기를 한 틀로 맞출 수 없다. */
    private static String usedBy(List<TemplateReference> definitions) {
        return USED_BY_DEFINITION
                + NameSummary.of(definitions.stream().map(TemplateReference::label).toList(), NAMED_DEFINITIONS, "개");
    }
}
