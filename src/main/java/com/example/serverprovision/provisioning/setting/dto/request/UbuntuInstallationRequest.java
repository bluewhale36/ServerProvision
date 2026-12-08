package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

import java.util.List;

/**
 * Ubuntu(Debian 계열) OS 설치 요청 ({@code "osFamily": "DEBIAN_BASED"}).
 *
 * <p>root 비밀번호 필드가 없다(사용자 확정 2026-07-05): autoinstall 은 root 잠금이 기본이고
 * identity 사용자(1+ 필수, 계열 검사기 검증)로 접속한다. 추가 패키지는 OS 설치가 아니라 OS 설정 단계가 맡는다(E4-1-c 토론 Q7).</p>
 */
@Getter
public class UbuntuInstallationRequest extends LinuxInstallationRequest {

    /** 설치 후 시스템 hostname. autoinstall {@code identity.hostname} 에 대응한다. 빈 값은 {@code @NotBlank} 한 줄만 낸다(HF33 F-2). */
    @jakarta.validation.constraints.NotBlank(message = "호스트명은 필수 값입니다.")
    @jakarta.validation.constraints.Size(max = 253, message = "호스트명은 253자를 넘을 수 없습니다.")
    @jakarta.validation.constraints.Pattern(
            regexp = "^\\s*$|^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*$",
            message = "호스트명은 소문자, 숫자, 하이픈, 마침표만 쓸 수 있습니다.")
    private final String hostname;

    /** OpenSSH 서버를 설치하는가. autoinstall {@code ssh.install-server} 에 대응한다. 값이 없던 저장본은 켬으로 읽는다(토론 Q11). */
    private final boolean installSshServer;

    /** 비밀번호 SSH 로그인을 허용하는가. autoinstall {@code ssh.allow-pw} 에 대응하고 OpenSSH 서버를 설치할 때만 뜻이 있다. */
    private final boolean allowSshPassword;

    @JsonCreator
    public UbuntuInstallationRequest(
            @JsonProperty("osMetadataId")     Long osMetadataId,
            @JsonProperty("isoId")            Long isoId,
            @JsonProperty("timezone")         TimezoneRequest timezone,
            @JsonProperty("partitions")       List<PartitionRequest> partitions,
            @JsonProperty("users")            List<UserRequest> users,
            @JsonProperty("hostname")         String hostname,
            @JsonProperty("installSshServer") Boolean installSshServer,
            @JsonProperty("allowSshPassword") Boolean allowSshPassword
    ) {
        super(osMetadataId, isoId, timezone, partitions, users);
        this.hostname = hostname;
        this.installSshServer = installSshServer == null || installSshServer;
        this.allowSshPassword = allowSshPassword == null || allowSshPassword;
    }

    /** 비밀번호 SSH 로그인이 실제로 열리는가. 상세 표시와 autoinstall 생성(E4-1-c-3)이 함께 읽는다. */
    public boolean sshPasswordLoginOpen() {
        return installSshServer && allowSshPassword;
    }

    @Override
    public OSFamily osFamily() {
        return OSFamily.DEBIAN_BASED;
    }

    @Override
    public UbuntuInstallationRequest withPatchedPasswords(PasswordPatch patch) {
        return new UbuntuInstallationRequest(
                osMetadataId, isoId, timezone, partitions, patchUsers(patch), hostname, installSshServer, allowSshPassword);
    }
}
