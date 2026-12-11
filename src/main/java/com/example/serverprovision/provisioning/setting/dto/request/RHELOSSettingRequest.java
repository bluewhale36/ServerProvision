package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;

import java.util.List;

/**
 * RHEL 계열 OS 설정 요청 ({@code "osFamily": "RHEL_BASED"}). 리눅스 공통부({@link LinuxOSSettingRequest})에 SELinux 모드를 더한다.
 */
@Getter
public class RHELOSSettingRequest extends LinuxOSSettingRequest {

    @NotBlank(message = "SELinux 모드는 필수 값입니다.")
    @Pattern(
            regexp = "^(enforcing|permissive|disabled)$",
            message = "SELinux 모드는 enforcing, permissive, disabled 중 하나여야 합니다."
    )
    private final String selinuxMode;

    @JsonCreator
    public RHELOSSettingRequest(
            @JsonProperty("osMetadataId")       Long osMetadataId,
            @JsonProperty("selinuxMode")        String selinuxMode,
            @JsonProperty("services")           List<ServiceDirectiveRequest> services,
            @JsonProperty("additionalPackages") List<String> additionalPackages,
            @JsonProperty("scripts")            List<OsSettingScriptRequest> scripts
    ) {
        super(osMetadataId, services, additionalPackages, scripts);
        this.selinuxMode = selinuxMode;
    }

    @Override
    public OSFamily osFamily() {
        return OSFamily.RHEL_BASED;
    }
}
