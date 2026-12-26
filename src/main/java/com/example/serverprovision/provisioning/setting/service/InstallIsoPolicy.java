package com.example.serverprovision.provisioning.setting.service;

import com.example.serverprovision.execution.engine.osinstall.InstallBlockReason;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.management.os.entity.ISO;
import com.example.serverprovision.management.os.repository.ISORepository;
import com.example.serverprovision.provisioning.setting.dto.request.LinuxInstallationRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 리눅스 정의서가 고른 ISO 로 설치해도 되는가(HF72). 개시 가드와 개시 버튼, 설치 단계의 준비도, 정의서 상세의 경고가 함께 읽는다.
 * 설치기는 ISO 의 경로만 읽으므로 여기서 막지 않으면, 휴지통으로 보낸 ISO 의 원래 자리에 놓인 다른 파일로도 설치된다.
 * Windows 설치는 ISO 자원이 아니라 따로 둔 설치 원본을 써서 대상이 아니다.
 */
@Component
@RequiredArgsConstructor
public class InstallIsoPolicy {

    private final ISORepository isoRepository;

    /**
     * @param moment 막힌 문장이 안내할 다음 행동을 가른다. 개시한 뒤에는 정의서를 다시 할당할 수 없다
     * @return 설치에 쓸 수 없는 까닭. 쓸 수 있으면 비어 있다
     */
    public <T> Optional<InstallResolution.Blocked<T>> blockOf(LinuxInstallationRequest install, InstallBlockReason.Moment moment) {
        if (install.getIsoId() == null) {
            return blocked(InstallBlockReason.ISO_NOT_SELECTED, null, moment);
        }
        Optional<ISO> found = isoRepository.findById(install.getIsoId());
        if (found.isEmpty()) {
            return blocked(InstallBlockReason.ISO_MISSING, null, moment);
        }
        ISO iso = found.get();
        if (iso.isDeleted()) {
            return blocked(InstallBlockReason.ISO_IN_TRASH, iso.getName(), moment);
        }
        return iso.isEnabled() ? Optional.empty() : blocked(InstallBlockReason.ISO_DISABLED, iso.getName(), moment);
    }

    private static <T> Optional<InstallResolution.Blocked<T>> blocked(InstallBlockReason reason, String isoName,
                                                                      InstallBlockReason.Moment moment) {
        return Optional.of(new InstallResolution.Blocked<>(reason, isoName, moment));
    }
}
