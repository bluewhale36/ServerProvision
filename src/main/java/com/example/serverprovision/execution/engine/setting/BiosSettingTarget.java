package com.example.serverprovision.execution.engine.setting;

import java.util.Map;

/**
 * 이 게스트에 적용할 BIOS 속성 목표다. 할당 때 얼려 둔 감지 보드의 템플릿 가운데 하나의 값이다. 구운 BIOS 펌웨어를 알면 그것을 선언한
 * 템플릿이고, 모르면 템플릿이 하나일 때만 그것이다. 하나로 정할 수 없으면 값 없이 막힌 사유를 든다.
 * 키는 AMI 속성명, 값은 JSON 원시값이라 Redfish PATCH {@code Attributes} 에 그대로 싣는다.
 * provisioning 의 VO 를 들지 않는다. execution 이 provisioning 을 참조하는 방향을 만들지 않기 위해서다.
 */
public record BiosSettingTarget(Map<String, Object> attributes, String blockReason) {

    public BiosSettingTarget {
        attributes = Map.copyOf(attributes);
    }

    public BiosSettingTarget(Map<String, Object> attributes) {
        this(attributes, null);
    }

    /** 감지 보드의 템플릿 가운데 구운 펌웨어에 쓸 것을 하나로 정할 수 없다(U10). 건너뛰지 않고 실패한다. */
    public static BiosSettingTarget blocked(String reason) {
        return new BiosSettingTarget(Map.of(), reason);
    }

    public boolean isBlocked() {
        return blockReason != null;
    }

    /** 적용할 템플릿이 없다(NO_TARGET). 정할 수 없는 경우는 따로 실패하므로 여기 들지 않는다. */
    public boolean isEmpty() {
        return attributes.isEmpty() && !isBlocked();
    }
}
