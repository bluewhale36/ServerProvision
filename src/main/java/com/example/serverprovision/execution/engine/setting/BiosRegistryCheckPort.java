package com.example.serverprovision.execution.engine.setting;

import com.example.serverprovision.global.redfish.RedfishTarget;

import java.util.Map;
import java.util.UUID;

/**
 * BIOS 설정을 보내기 직전의 대조 확장점. BMC 에서 지금의 속성 JSON 을 받아 목표값이 허용값 안에 있는지 본다.
 * 구현은 속성 JSON 파서를 아는 provisioning 쪽이 한다. 받은 자료는 저장하지 않는다.
 *
 * <p>집행을 막지 않는다. 받지 못하거나 읽지 못하면 {@link RegistryCheck#unavailable()} 로 답하고 예외를 올리지 않는다.
 * 그 경우 값을 그대로 보내고 BMC 의 400 이 안전망이 된다.</p>
 */
public interface BiosRegistryCheckPort {

    RegistryCheck check(UUID guestServerId, RedfishTarget target, Map<String, Object> attributes);
}
