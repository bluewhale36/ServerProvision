package com.example.serverprovision.execution.engine.osinstall.ossetting;

import java.util.Objects;

/** 설치 설정에 실을 서비스 하나와 그 지시(kickstart {@code services} 명령, autoinstall late-commands 의 {@code systemctl}). */
public record ServiceDirective(String name, ServiceIntent intent) {

    public ServiceDirective {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(intent, "intent");
    }
}
