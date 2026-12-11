package com.example.serverprovision.execution.engine.rhel;

import com.example.serverprovision.execution.engine.osinstall.ServingTokenRegistry;
import com.example.serverprovision.execution.engine.osinstall.TreeServingTokenRegistry;
import com.example.serverprovision.global.security.springsecurity.guest.GuestCredential;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** RHEL 설치(kickstart · 설치 트리)의 일회용 URL 발급소(E4-1-b-4-2). 발급 · 회수 규칙은 {@link ServingTokenRegistry} 와 같다. */
@Component
public class RhelInstallTokenRegistry extends TreeServingTokenRegistry<RhelServing> {

    static final String KICKSTART_FILE = "ks.cfg";

    public RhelInstallTokenRegistry(@Value("${pxe.server.base-url:}") String baseUrl) {
        super(baseUrl);
    }

    @Override
    public GuestCredential.ServingKind kind() {
        return GuestCredential.ServingKind.RHEL;
    }

    @Override
    protected String logTag() {
        return "rhelinstall";
    }


    public String kickstartUrlOf(UUID token) {
        return urlOf(token) + "/" + KICKSTART_FILE;
    }
}
