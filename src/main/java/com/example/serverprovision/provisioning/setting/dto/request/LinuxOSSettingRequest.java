package com.example.serverprovision.provisioning.setting.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;

import java.util.List;

/**
 * 리눅스 계열 OS 설정의 공통부(E4-1-b-7 의 RHEL 계약에서 E4-1-c-6 에서 올림). systemd 서비스 지시, 추가 패키지, 설치 중 차례로
 * 실행할 사용자 스크립트를 담는다. 설치 계약의 {@link LinuxInstallationRequest} 와 같은 2단 모양이다.
 */
@Getter
public abstract class LinuxOSSettingRequest extends OSSettingRequest {

    /** 스크립트 개수 상한. 폼이 같은 값을 받아 추가 버튼을 잠근다. */
    public static final int MAX_SCRIPTS = 10;

    /**
     * 서비스 지시 · 추가 패키지 개수와 이름 길이 상한. 첫 부팅 보고가 지시한 서비스와 패키지마다 관측값 하나를 돌려보내므로 보고 계약
     * ({@code OsSettingObservationRequest})이 같은 상수를 읽는다. 정의서가 이보다 많이 담으면 보고가 400 으로 끝나 완료가 사라진다.
     */
    public static final int MAX_SERVICES = 200;
    public static final int MAX_PACKAGES = 500;
    public static final int MAX_NAME_LENGTH = 256;

    /** systemd 서비스 지시 목록. 빈 리스트 허용. */
    @NotNull(message = "서비스 지시 목록은 필수 값입니다.")
    @Size(max = MAX_SERVICES, message = "서비스 지시는 {max} 개까지 넣을 수 있습니다.")
    @Valid
    protected final List<ServiceDirectiveRequest> services;

    /** 추가 패키지 목록(RHEL dnf, Ubuntu apt). 빈 리스트 허용. */
    @NotNull(message = "추가 패키지 목록은 필수 값입니다.")
    @Size(max = MAX_PACKAGES, message = "추가 패키지는 {max} 개까지 넣을 수 있습니다.")
    protected final List<@jakarta.validation.constraints.Pattern(
            regexp = "^[A-Za-z0-9][A-Za-z0-9._+-]*$",
            message = "패키지명은 영숫자로 시작하고 . _ + - 만 쓸 수 있습니다.")
            @Size(max = MAX_NAME_LENGTH, message = "패키지명은 {max}자 이하여야 합니다.") String> additionalPackages;

    /** 정의서에 적은 순서대로 실행한다. 없던 저장본은 빈 목록으로 읽는다. */
    @Size(max = MAX_SCRIPTS, message = "스크립트는 10 개까지 넣을 수 있습니다.")
    @Valid
    protected final List<OsSettingScriptRequest> scripts;

    protected LinuxOSSettingRequest(Long osMetadataId, List<ServiceDirectiveRequest> services, List<String> additionalPackages,
                                    List<OsSettingScriptRequest> scripts) {
        super(osMetadataId);
        this.services = services != null ? services : List.of();
        this.additionalPackages = additionalPackages != null ? additionalPackages : List.of();
        this.scripts = scripts != null ? scripts : List.of();
    }
}
