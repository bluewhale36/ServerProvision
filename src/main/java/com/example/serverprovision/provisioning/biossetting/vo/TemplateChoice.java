package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 한 메인보드의 템플릿 가운데 그 BIOS 펌웨어를 선언(기준 · 호환)한 것들(U10 Q5). 정의서는 펌웨어 하나에 템플릿 하나를 고르므로
 * 정상은 하나다. 없으면 그 펌웨어 위에 적용할 값이 없고, 둘 이상이면 어느 값을 쓸지 정할 수 없다.
 * 판정(할당 · 개시 · 굽기 직전) · 실행 · 정의서 경고 · 승인 창이 같은 고르기를 쓴다.
 */
public record TemplateChoice(List<BiosSettingTemplate> candidates, List<BiosSettingTemplate> declaring) {

    public TemplateChoice {
        candidates = List.copyOf(candidates);
        declaring = List.copyOf(declaring);
    }

    /** @param boardTemplates 같은 메인보드의 템플릿들. 보드로 거르는 것은 호출자 몫이다 */
    public static TemplateChoice among(Collection<BiosSettingTemplate> boardTemplates, Long firmwareId) {
        return new TemplateChoice(List.copyOf(boardTemplates),
                boardTemplates.stream().filter(template -> template.declares(firmwareId)).toList());
    }

    /** 하나로 정해졌으면 그 템플릿. */
    public Optional<BiosSettingTemplate> single() {
        return declaring.size() == 1 ? Optional.of(declaring.getFirst()) : Optional.empty();
    }

    public boolean none() {
        return declaring.isEmpty();
    }

    public boolean ambiguous() {
        return declaring.size() > 1;
    }

    /** 둘 이상일 때의 사유. 할당 · 개시 · 굽기 직전 · 실행이 같은 문장을 쓴다. */
    public String ambiguityReason(String firmwareVersion) {
        return "템플릿 '" + declaring.get(0).getName() + "' 와 '" + declaring.get(1).getName() + "' 가 구울 BIOS 펌웨어("
                + firmwareVersion + ")를 함께 선언해 적용할 템플릿을 정할 수 없습니다.";
    }
}
