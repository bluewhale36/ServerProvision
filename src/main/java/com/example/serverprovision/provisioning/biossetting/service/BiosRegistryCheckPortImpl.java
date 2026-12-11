package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.setting.BiosRegistryCheckPort;
import com.example.serverprovision.execution.engine.setting.RegistryCheck;
import com.example.serverprovision.global.redfish.RedfishBiosService;
import com.example.serverprovision.global.redfish.RedfishRegistry;
import com.example.serverprovision.global.redfish.RedfishTarget;
import com.example.serverprovision.global.redfish.RedfishUpdateService;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * BIOS 설정 직전 대조의 구현. BMC 에서 지금의 속성 JSON 을 받아 목표값을 대조하고 저장하지 않는다.
 * 손으로 올린 자료가 그 펌웨어의 것이 아니어도 여기서는 서버에 실제로 든 BIOS 의 허용값으로 본다.
 * 판정 규칙은 템플릿과 같은 {@link BiosSettingValues#staleAgainst} 하나다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BiosRegistryCheckPortImpl implements BiosRegistryCheckPort {

    private final RedfishUpdateService updateService;
    private final RedfishBiosService biosService;
    private final BiosRegistryParser registryParser;

    @Override
    public RegistryCheck check(UUID guestServerId, RedfishTarget target, Map<String, Object> attributes) {
        try {
            RedfishRegistry registry = biosService.registry(target);
            BiosRegistryParser.ParsedRegistry parsed = registryParser.parse(
                    new ByteArrayInputStream(registry.rawJson().getBytes(StandardCharsets.UTF_8)));
            List<String> violations = toValues(attributes).staleAgainst(parsed.attributes()).stream()
                    .map(BiosStaleValue::message)
                    .toList();
            return RegistryCheck.checked(currentVersion(target), violations);
        } catch (RuntimeException e) {
            log.warn("[setting] {} — 속성 JSON 대조 불가, BMC 판정에 맡김 : {}", guestServerId, e.getMessage());
            return RegistryCheck.unavailable();
        }
    }

    /** 실패 사유에 넣을 지금의 BIOS 버전. 읽지 못해도 대조 결과는 쓸 수 있으므로 그때는 null 로 둔다. */
    private String currentVersion(RedfishTarget target) {
        try {
            String version = updateService.firmwareInventory(target, FirmwareAxis.BIOS.getInventoryMember())
                    .path("Version").asString("").trim();
            return version.isBlank() ? null : version;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 집행 목표(Redfish 본문 모양)를 템플릿 값 모양으로 바꾼다. 판정 규칙을 하나로 두기 위해서다. */
    private static BiosSettingValues toValues(Map<String, Object> attributes) {
        Map<BiosAttributeName, BiosAttributeValue> entries = new LinkedHashMap<>();
        attributes.forEach((name, value) -> entries.put(BiosAttributeName.of(name), toValue(value)));
        return new BiosSettingValues(entries);
    }

    private static BiosAttributeValue toValue(Object value) {
        if (value instanceof Boolean b) {
            return BiosAttributeValue.ofBoolean(b);
        }
        if (value instanceof Number n) {
            return BiosAttributeValue.ofLong(n.longValue());
        }
        return BiosAttributeValue.ofString(String.valueOf(value));
    }
}
