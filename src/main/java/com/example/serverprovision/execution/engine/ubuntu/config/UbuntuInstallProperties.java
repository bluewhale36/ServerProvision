package com.example.serverprovision.execution.engine.ubuntu.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Ubuntu 설치 설정({@code provision.ubuntu-install.*}, E4-1-c-3).
 *
 * @param mirrorUrl 설치 중 패키지를 받을 미러. 설치마다 같은 미러를 쓰려고 geoip 를 끄고 이 주소를 적는다(토론 Q14)
 */
@ConfigurationProperties(prefix = "provision.ubuntu-install")
public record UbuntuInstallProperties(String mirrorUrl) {

    public static final String DEFAULT_MIRROR_URL = "http://archive.ubuntu.com/ubuntu";

    public UbuntuInstallProperties {
        if (mirrorUrl == null || mirrorUrl.isBlank()) {
            mirrorUrl = DEFAULT_MIRROR_URL;
        }
        mirrorUrl = mirrorUrl.strip();
        if (!mirrorUrl.startsWith("http://") && !mirrorUrl.startsWith("https://")) {
            throw new IllegalStateException("provision.ubuntu-install.mirror-url 은 http(s) 주소여야 한다 : " + mirrorUrl);
        }
    }
}
