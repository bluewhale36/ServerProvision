package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.provisioning.setting.dto.request.LinuxInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.OSInstallationRequest;
import com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException;
import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Debian 계열 설치 참조 검사 — 계열 고유 자원 참조는 없고(hostname/패키지 문자열은 참조 아님),
 * 리눅스 공통 파티션 · 계정 규칙과 Ubuntu 접근 규칙(로그인할 수 있는 sudo 사용자)을 검증한다. hostname·패키지 형식은 Layer A(@Pattern, U2-4)가 담당 —
 * 이후 autoinstall 고유 규칙이 생기면 이 빈에서 자란다.
 */
@Component
public class DebianInstallationFamilyInspector implements OSInstallationFamilyInspector {

    @Override
    public OSFamily family() {
        return OSFamily.DEBIAN_BASED;
    }

    /**
     * Ubuntu 는 LTS 판 상수(22.04 · 24.04)일 때 설치할 수 있다(E4-1-c-4, c-1 plan Q19 의 차단 해제). 옛 판 없는 상수는 정책
     * ({@code OsInstallTargetPolicy})이 이 검사기보다 먼저 막는다.
     */
    @Override
    public String installBlockReason(OSMetadata os) {
        return os.getOsName().ubuntuInstallable() ? null : unsupportedReason();
    }

    /** "Ubuntu 22.04, 24.04 만 설치할 수 있습니다." 지원 판을 카탈로그에서 읽는다(RHEL 검사기와 같은 방식). */
    static String unsupportedReason() {
        List<OSName> supported = OSName.registrableValues().stream()
                .filter(OSName::ubuntuInstallable).toList();
        String releases = supported.stream()
                .map(name -> name.getVersionRule().releaseLine(name.getMajor())).collect(Collectors.joining(", "));
        return supported.get(0).getDisplayName() + " " + releases + " 만 설치할 수 있습니다.";
    }

    @Override
    public void validateReferences(OSInstallationRequest request) {
        LinuxInstallationRequest linux = (LinuxInstallationRequest) request;
        LinuxPartitionRules.validate(linux.getPartitions());
        LinuxAccountRules.validateUsers(linux.getUsers(), family());
        // Ubuntu autoinstall 은 root 잠금 기본 — identity 사용자 1+ 필수(사용자 확정 2026-07-05). root 를 여는 길이 sudo 뿐이라
        // 로그인할 수 있는 sudo 사용자를 센다.
        if (!LinuxAccountRules.anyLoginSudoer(linux.getUsers())) {
            throw InvalidUserAccessException.ubuntuUserRequired();
        }
    }

    @Override
    public List<String> describeDeprecatedReferences(OSInstallationRequest request) {
        return List.of();
    }
}
