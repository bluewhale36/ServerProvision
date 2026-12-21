package com.example.serverprovision.execution.engine.osinstall.ossetting;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HF55 — kickstart %post 와 autoinstall late-commands 가 함께 쓰는 서비스 지시 줄. */
class OsSettingPlanServiceCommandsTest {

    private static OsSettingPlan plan(ServiceDirective... services) {
        return new OsSettingPlan(Optional.empty(), List.of(services), List.of(), List.of());
    }

    @Test
    @DisplayName("켜기 묶음, 끄기 묶음 순이고 줄마다 || true 라 없는 이름이 설치를 멈추지 않는다")
    void enableThenDisable() {
        assertThat(plan(new ServiceDirective("firewalld", ServiceIntent.DISABLE), new ServiceDirective("httpd", ServiceIntent.ENABLE),
                new ServiceDirective("no_named_service_test", ServiceIntent.ENABLE)).serviceCommands())
                .containsExactly("systemctl enable httpd || true",
                        "systemctl enable no_named_service_test || true",
                        "systemctl disable firewalld || true");
        assertThat(plan().serviceCommands()).isEmpty();
    }

    @Test
    @DisplayName("HF55 CP5 D-1: 저장 검증과 같은 형식을 렌더 시점에도 본다. 셸 특수 문자가 든 이름(바뀐 저장본)은 프로그램 오류로 막는다")
    void unsafeName() {
        for (String name : List.of("a b", "httpd;id", "x$(id)", "a|b", "a&b", "a`id`", "a\\b")) {
            assertThatThrownBy(() -> plan(new ServiceDirective(name, ServiceIntent.ENABLE)).serviceCommands())
                    .as(name).isInstanceOf(IllegalStateException.class);
        }
        assertThat(plan(new ServiceDirective("getty@tty1.service", ServiceIntent.ENABLE)).serviceCommands())
                .containsExactly("systemctl enable getty@tty1.service || true");
    }
}
