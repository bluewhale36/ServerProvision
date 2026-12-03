package com.example.serverprovision.provisioning.setting.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class SettingProcessTypeTest {

    @Test
    @DisplayName("OS 설치의 선행 단계는 RAID 구성이다(설치 디스크를 RAID 의 OS 영역 볼륨으로 정함)")
    void osInstallationRequiresRaidConfiguration() {
        assertThat(SettingProcessType.OS_INSTALLATION.requiredStep()).contains(SettingProcessType.RAID_CONFIGURATION);
    }

    @Test
    @DisplayName("OS 후처리 설정은 OS 설치를 선행으로 둔다(E4-1-b-7) — 연쇄로 RAID 구성까지 이어진다")
    void osSettingRequiresOsInstallation() {
        assertThat(SettingProcessType.OS_SETTING.requiredStep()).contains(SettingProcessType.OS_INSTALLATION);
        assertThat(SettingProcessType.OS_SETTING.isPaletteExposed()).isTrue();
    }

    @Test
    @DisplayName("BIOS 설정의 선행 단계는 펌웨어 업데이트다. 템플릿의 값을 대 볼 펌웨어가 굽기 목표 하나로 정해진다")
    void biosSettingRequiresFirmwareUpdate() {
        assertThat(SettingProcessType.BASIC_SETTING.requiredStep()).contains(SettingProcessType.BASIC_UPDATE);
    }

    @Test
    @DisplayName("펌웨어 업데이트와 RAID 구성에는 선행 단계가 없다")
    void othersRequireNothing() {
        assertThat(Arrays.stream(SettingProcessType.values())
                .filter(type -> type.requiredStep().isEmpty()))
                .containsExactly(SettingProcessType.BASIC_UPDATE, SettingProcessType.RAID_CONFIGURATION);
    }
}
