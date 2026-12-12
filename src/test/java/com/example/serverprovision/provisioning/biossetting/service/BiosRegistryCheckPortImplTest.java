package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.execution.engine.setting.RegistryCheck;
import com.example.serverprovision.global.redfish.RedfishBiosService;
import com.example.serverprovision.global.redfish.RedfishError;
import com.example.serverprovision.global.redfish.RedfishRegistry;
import com.example.serverprovision.global.redfish.RedfishRequestException;
import com.example.serverprovision.global.redfish.RedfishTarget;
import com.example.serverprovision.global.redfish.RedfishUpdateService;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * BIOS 설정 직전 대조. BMC 에서 지금의 속성 JSON 을 받아 템플릿과 같은 규칙으로 대조한다. 이 구현은 저장소를 갖지 않아
 * 받은 자료를 남기지 않고, 어떤 실패도 밖으로 내지 않는다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosRegistryCheckPortImplTest {

    private static final UUID GUEST = UUID.randomUUID();
    private static final RedfishTarget TARGET = new RedfishTarget("10.0.0.9", "SN-1");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String F44_REGISTRY = """
            {"RegistryEntries":{"Attributes":[
              {"AttributeName":"Whitley0000","Type":"Enumeration","DisplayName":"SpeedStep","ReadOnly":false,"ResetRequired":false,"DefaultValue":"Enable",
               "Value":[{"ValueName":"Disable","ValueDisplayName":"Disable"},{"ValueName":"Enable","ValueDisplayName":"Enable"}]},
              {"AttributeName":"Whitley0004","Type":"Enumeration","DisplayName":"Package C State","ReadOnly":false,"ResetRequired":false,"DefaultValue":"Auto",
               "Value":[{"ValueName":"C0/C1 state","ValueDisplayName":"C0/C1"},{"ValueName":"Auto","ValueDisplayName":"Auto"}]}
            ]}}""";

    @Mock RedfishUpdateService updateService;
    @Mock RedfishBiosService biosService;

    private BiosRegistryCheckPortImpl port;

    @BeforeEach
    void setUp() {
        port = new BiosRegistryCheckPortImpl(updateService, biosService, new BiosRegistryParser());
        given(updateService.firmwareInventory(any(), any())).willReturn(JSON.readTree("{\"Version\":\"F44\"}"));
        given(biosService.registry(any())).willReturn(
                new RedfishRegistry("BiosAttributeRegistry", "/redfish/v1/Registries/BiosAttributeRegistry.json", F44_REGISTRY));
    }

    @Test
    @DisplayName("BMC 에서 받은 속성 JSON 으로 대조해 허용값 밖의 'Disabled' 를 잡는다. 사유에 쓸 BIOS 버전을 함께 든다")
    void findsViolation() {
        RegistryCheck check = port.check(GUEST, TARGET, Map.of("Whitley0000", "Disabled", "Whitley0004", "C0/C1 state"));

        assertThat(check.available()).isTrue();
        assertThat(check.hasViolations()).isTrue();
        assertThat(check.violations()).containsExactly("Whitley0000 = Disabled(허용 값: Disable, Enable)");
        assertThat(check.biosVersion()).isEqualTo("F44");
        assertThat(check.mismatchDetail()).isEqualTo(
                "BIOS 설정 템플릿이 이 보드의 BIOS(F44)와 맞지 않습니다: Whitley0000 = Disabled(허용 값: Disable, Enable)");
    }

    @Test
    @DisplayName("값이 모두 허용값 안이면 위반이 없다. 대조할 때마다 BMC 에서 다시 받는다(저장본이 없다)")
    void noViolation_fetchesEveryTime() {
        assertThat(port.check(GUEST, TARGET, Map.of("Whitley0000", "Disable")).hasViolations()).isFalse();
        assertThat(port.check(GUEST, TARGET, Map.of("Whitley0000", "Enable")).hasViolations()).isFalse();

        verify(biosService, times(2)).registry(TARGET);
    }

    @Test
    @DisplayName("속성 JSON 을 받지 못하거나 읽지 못하면 판정 없음으로 답하고 예외를 내지 않는다")
    void failures_areUnavailable() {
        willThrow(new RedfishRequestException(RedfishError.NOT_FOUND, "404", null)).given(biosService).registry(any());
        assertThat(port.check(GUEST, TARGET, Map.of("Whitley0000", "Disabled"))).isEqualTo(RegistryCheck.unavailable());

        org.mockito.Mockito.reset(biosService);
        given(biosService.registry(any())).willReturn(new RedfishRegistry("r", "/uri", "{not json"));
        RegistryCheck broken = port.check(GUEST, TARGET, Map.of("Whitley0000", "Disabled"));
        assertThat(broken.available()).isFalse();
        assertThat(broken.hasViolations()).isFalse();
    }

    @Test
    @DisplayName("BIOS 버전을 읽지 못해도 대조는 한다. 사유에는 버전 없이 쓴다")
    void versionUnreadable_stillChecks() {
        given(updateService.firmwareInventory(any(), any())).willReturn(JSON.readTree("{}"));
        RegistryCheck blank = port.check(GUEST, TARGET, Map.of("Whitley0000", "Disabled"));
        assertThat(blank.hasViolations()).isTrue();
        assertThat(blank.biosVersion()).isNull();
        assertThat(blank.mismatchDetail()).startsWith("BIOS 설정 템플릿이 이 보드의 BIOS 와 맞지 않습니다: Whitley0000 = Disabled");

        willThrow(new RedfishRequestException(RedfishError.NOT_FOUND, "404", null))
                .given(updateService).firmwareInventory(any(), any());
        assertThat(port.check(GUEST, TARGET, Map.of("Whitley0000", "Disabled")).violations()).hasSize(1);
    }

    @Test
    @DisplayName("판정 없음은 위반 없음과 다르다: available 이 false 면 위반 목록이 있어도 막지 않는다")
    void unavailableIsNotClean() {
        assertThat(new RegistryCheck(false, null, List.of("x")).hasViolations()).isFalse();
        assertThat(RegistryCheck.unavailable().hasViolations()).isFalse();
    }
}
