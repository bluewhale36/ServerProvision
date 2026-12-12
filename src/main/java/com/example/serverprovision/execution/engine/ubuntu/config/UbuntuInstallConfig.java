package com.example.serverprovision.execution.engine.ubuntu.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Ubuntu 설치 설정을 켠다(E4-1-c-3). */
@Configuration
@EnableConfigurationProperties(UbuntuInstallProperties.class)
public class UbuntuInstallConfig {
}
