package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.osinstall.ServingTokenRegistry;
import com.example.serverprovision.execution.engine.osinstall.TreeServingTokenRegistry;
import com.example.serverprovision.global.security.springsecurity.guest.GuestCredential;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Ubuntu 설치(커널 · initrd · ISO · seed)의 일회용 URL 발급소. 발급 · 회수 규칙은 {@link ServingTokenRegistry} 와 같다. */
@Component
public class UbuntuInstallTokenRegistry extends TreeServingTokenRegistry<UbuntuServing> {

    /** casper 는 url= 이 .iso 로 끝날 때만 ISO 를 네트워크로 받는다. */
    static final String ISO_FILE = "install.iso";
    static final String SEED_PATH = "seed";

    public UbuntuInstallTokenRegistry(@Value("${pxe.server.base-url:}") String baseUrl) {
        super(baseUrl);
    }

    @Override
    public GuestCredential.ServingKind kind() {
        return GuestCredential.ServingKind.UBUNTU;
    }

    @Override
    protected String logTag() {
        return "ubuntuinstall";
    }


    /** cloud-init NoCloud seed 주소(E4-1-c-4). 설치 프로그램은 이 아래 meta-data · user-data 를 받고, 주소 끝의 '/' 가 있어야 한다. */
    public String seedUrlOf(UUID token) {
        return urlOf(token) + "/" + SEED_PATH + "/";
    }

    /** 커널 인자 {@code url=} 에 넣을 ISO URL. */
    public String isoUrlOf(UUID token) {
        return urlOf(token) + "/" + ISO_FILE;
    }
}
