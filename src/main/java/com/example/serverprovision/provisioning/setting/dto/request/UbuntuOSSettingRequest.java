package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Ubuntu(Debian 계열) OS 설정 요청 ({@code "osFamily": "DEBIAN_BASED"}, E4-1-c-6). 리눅스 공통부만 쓴다. Ubuntu 는 AppArmor 가 기본으로
 * 켜져 있어 SELinux 같은 보안 모드 항목을 두지 않는다(토론 Q13).
 */
public class UbuntuOSSettingRequest extends LinuxOSSettingRequest {

    @JsonCreator
    public UbuntuOSSettingRequest(
            @JsonProperty("osMetadataId")       Long osMetadataId,
            @JsonProperty("services")           List<ServiceDirectiveRequest> services,
            @JsonProperty("additionalPackages") List<String> additionalPackages,
            @JsonProperty("scripts")            List<OsSettingScriptRequest> scripts
    ) {
        super(osMetadataId, services, additionalPackages, scripts);
    }

    @Override
    public OSFamily osFamily() {
        return OSFamily.DEBIAN_BASED;
    }
}
