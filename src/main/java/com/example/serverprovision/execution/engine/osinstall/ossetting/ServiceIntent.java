package com.example.serverprovision.execution.engine.osinstall.ossetting;

import java.util.EnumSet;
import java.util.Set;

/**
 * 정의서의 서비스 지시와 그 지시가 이뤄졌다고 볼 관측 상태, 설치 때 실행할 systemctl 동사. masked 는 disabled 보다 강한 비활성이라 비활성
 * 지시를 채운다.
 */
public enum ServiceIntent {
    ENABLE("enable", EnumSet.of(ServiceEnablement.ENABLED)),
    DISABLE("disable", EnumSet.of(ServiceEnablement.DISABLED, ServiceEnablement.MASKED));

    private final String systemctlVerb;
    private final Set<ServiceEnablement> satisfying;

    ServiceIntent(String systemctlVerb, Set<ServiceEnablement> satisfying) {
        this.systemctlVerb = systemctlVerb;
        this.satisfying = satisfying;
    }

    public String systemctlVerb() {
        return systemctlVerb;
    }

    public boolean isSatisfiedBy(ServiceEnablement observed) {
        return satisfying.contains(observed);
    }
}
