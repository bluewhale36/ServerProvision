package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import org.springframework.stereotype.Component;

/** Ubuntu(Debian 계열) OS 설정 참조 검사(E4-1-c-6). 규칙은 RHEL 과 같은 {@link LinuxOSSettingFamilyInspector} 다. */
@Component
public class UbuntuOSSettingFamilyInspector extends LinuxOSSettingFamilyInspector {

    @Override
    public OSFamily family() {
        return OSFamily.DEBIAN_BASED;
    }
}
