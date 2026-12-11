package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.osinstall.OsInstallTimeoutPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Ubuntu 설치의 시한 값({@code provision.ubuntu-install.*}, E4-1-c-4). RHEL 과 같은 기본값으로 시작하고 실기에서 잰 뒤 맞춘다(plan Q25). */
@Component
public class UbuntuInstallTimeoutPolicy extends OsInstallTimeoutPolicy {

    public UbuntuInstallTimeoutPolicy(
            @Value("${provision.ubuntu-install.install-timeout:60m}") Duration installTimeout,
            @Value("${provision.ubuntu-install.max-reentries:5}") int maxReentries,
            @Value("${provision.ubuntu-install.sweep-grace:30m}") Duration sweepGrace) {
        super(installTimeout, maxReentries, sweepGrace);
    }
}
