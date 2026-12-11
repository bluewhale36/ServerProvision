package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.biossetting.enums.BiosStaleKind;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;

import java.util.List;
import java.util.Map;

/** 속성 JSON 과 어긋난 값 1 건. 상세의 경고 행, 호환 판정, 할당 차단 사유, BIOS 설정 직전 대조가 모두 이 값에서 나온다. */
public record BiosStaleValue(BiosAttributeName name, String storedRaw, BiosStaleKind kind, List<String> allowed) {

    public BiosStaleValue {
        allowed = List.copyOf(allowed);
    }

    public String message() {
        return kind.message(name.value(), storedRaw, allowed);
    }

    /** 항목 이름을 뺀 사유. */
    public String detail() {
        return kind.detail(storedRaw, allowed);
    }

    /** 화면 이름, 속성 이름, 사유를 이은 한 줄. 화면 이름은 그 속성 JSON 에 그 속성이 있을 때만 붙는다. */
    public String lineIn(Map<BiosAttributeName, BiosAttribute> registry) {
        BiosAttribute attribute = registry.get(name);
        String displayName = attribute == null ? "" : attribute.trimmedDisplayName();
        return (displayName.isBlank() ? "" : displayName + " ") + name.value() + " " + detail();
    }
}
