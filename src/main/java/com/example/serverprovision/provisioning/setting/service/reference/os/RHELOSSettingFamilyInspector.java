package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import org.springframework.stereotype.Component;

/** RHEL 계열 OS 설정 참조 검사. 규칙은 {@link LinuxOSSettingFamilyInspector} 이고 SELinux 값 형식은 Layer A 가 맡는다. */
@Component
public class RHELOSSettingFamilyInspector extends LinuxOSSettingFamilyInspector {

    @Override
    public OSFamily family() {
        return OSFamily.RHEL_BASED;
    }
}
