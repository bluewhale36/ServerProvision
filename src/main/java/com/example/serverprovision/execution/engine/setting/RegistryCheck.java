package com.example.serverprovision.execution.engine.setting;

import java.util.List;

/**
 * BIOS 설정 직전 대조의 결과. {@code available=false} 면 판정이 없는 것이지 어긋난 것이 없는 것이 아니다.
 * 호출자는 그 경우 값을 그대로 보내 BMC 의 판정에 맡긴다.
 *
 * @param available   속성 JSON 을 받아 대조까지 했는가
 * @param biosVersion 그때 BMC 가 보고한 BIOS 버전(읽지 못했으면 null)
 * @param violations  허용값 밖의 목표를 설명하는 문장들. 비어 있으면 맞는 것이다
 */
public record RegistryCheck(boolean available, String biosVersion, List<String> violations) {

    public RegistryCheck {
        violations = List.copyOf(violations);
    }

    /** 속성 JSON 을 받아 대조했다. 버전은 읽지 못했으면 null 이다. */
    public static RegistryCheck checked(String biosVersion, List<String> violations) {
        return new RegistryCheck(true, biosVersion, violations);
    }

    public static RegistryCheck unavailable() {
        return new RegistryCheck(false, null, List.of());
    }

    public boolean hasViolations() {
        return available && !violations.isEmpty();
    }

    /** 어긋났을 때 원장에 남기는 사유. 버전을 읽지 못했으면 버전 없이 쓴다(영문 뒤의 조사는 띄운다). */
    public String mismatchDetail() {
        String bios = biosVersion == null ? "BIOS 와" : "BIOS(" + biosVersion + ")와";
        return "BIOS 설정 템플릿이 이 보드의 " + bios + " 맞지 않습니다: " + String.join(", ", violations);
    }
}
