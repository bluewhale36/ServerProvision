package com.example.serverprovision.execution.engine.osinstall.ossetting;

import com.example.serverprovision.execution.engine.osinstall.InstallToken;

import java.util.List;
import java.util.Optional;
import java.util.Objects;

/**
 * 할당 스냅숏의 OS 설정 단계를 설치 설정 재료로 푼 값(E4-1-b-7, E4-1-c-6 에서 계열 공통으로). 설치 설정 생성(kickstart · autoinstall)과
 * 첫 부팅 판정이 같은 값을 읽어, 적용한 것과 확인하는 것이 어긋나지 않는다.
 *
 * @param selinux RHEL 만 있다. Ubuntu 는 empty 라 관측 · 판정에서 SELinux 항목이 빠진다
 */
public record OsSettingPlan(Optional<SelinuxMode> selinux, List<ServiceDirective> services, List<String> packages,
                            List<UserScript> scripts) {

    public OsSettingPlan {
        Objects.requireNonNull(selinux, "selinux");
        services = List.copyOf(services);
        packages = List.copyOf(packages);
        scripts = List.copyOf(scripts);
    }

    public List<String> serviceNames(ServiceIntent intent) {
        return services.stream().filter(service -> service.intent() == intent).map(ServiceDirective::name).toList();
    }

    /**
     * 설치 뒤 단계에서 실행할 서비스 지시(HF55). 켜기 묶음, 끄기 묶음 순이고 줄마다 {@code || true} 라 없는 이름은 그 줄만 실패하고 설치는
     * 계속된다. 결과는 첫 부팅 관측이 판정한다. kickstart {@code %post} 와 autoinstall late-commands 가 같은 줄을 싣는다.
     */
    public List<String> serviceCommands() {
        return java.util.stream.Stream.of(ServiceIntent.ENABLE, ServiceIntent.DISABLE)
                .flatMap(intent -> serviceNames(intent).stream()
                        .map(name -> "systemctl " + intent.systemctlVerb() + " " + ServiceDirective.shellSafe(name) + " || true"))
                .toList();
    }

    /** 첫 부팅 보고가 관측할 목록. report.env 뒤에 붙는다. 판정은 서버가 하므로 셸은 이 목록의 상태만 읽어 보낸다. */
    public String reportChecks() {
        List<String> lines = new java.util.ArrayList<>();
        selinux.ifPresent(mode -> lines.add("SPV_CHECK_SELINUX='1'"));
        lines.add("SPV_CHECK_SERVICES='" + joinTokens(services.stream().map(ServiceDirective::name).toList()) + "'");
        lines.add("SPV_CHECK_PACKAGES='" + joinTokens(packages) + "'");
        lines.add("SPV_SCRIPT_COUNT='" + scripts.size() + "'");
        return "\n" + String.join("\n", lines);
    }

    private static String joinTokens(List<String> values) {
        return values.stream().map(InstallToken::check).collect(java.util.stream.Collectors.joining(" "));
    }
}
