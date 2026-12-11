package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan;

import java.util.Optional;
import java.util.UUID;

/**
 * Ubuntu 설치 목표 공급 SPI(Service Provider Interface, E4-1-c-3). 구현은 할당 스냅숏을 아는 provisioning 측이 한다
 * ({@code RhelInstallationResolutionProvider} 와 같은 역전 구조). empty = 활성 할당이 없거나 OS 설치 단계가 없거나 Ubuntu 정의서가 아니다.
 */
public interface UbuntuInstallationResolutionProvider {

    Optional<InstallResolution<UbuntuInstallTarget>> resolveFor(UUID guestServerId);

    /** 활성 할당의 OS 설정 목표만 읽는다(E4-1-c-6). 첫 부팅 판정이 설치 재료(카탈로그 · 비밀번호)를 다시 풀지 않게 한다. */
    Optional<OsSettingPlan> osSettingFor(UUID guestServerId);
}
