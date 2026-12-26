package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.osinstall.InstallBlockReason;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallTarget;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallationResolutionProvider;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.setting.dto.request.UbuntuInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UbuntuOSSettingRequest;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.service.InstallIsoPolicy;
import com.example.serverprovision.provisioning.setting.service.LinuxPasswordHasher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Ubuntu 설치 목표 공급(E4-1-c-3). 활성 스냅숏의 Ubuntu 설치 payload 를 autoinstall 재료로 해석한다. 사용자 · 파티션 변환은
 * RHEL 해석과 같은 {@link LinuxInstallMaterials} 를 쓰고, 파티션 형식은 curtin 이름으로 바꾼다. 판 상수가 아닌 OS(옛 Ubuntu)는 막는다.
 */
@Component
@RequiredArgsConstructor
public class UbuntuInstallationResolutionProviderImpl implements UbuntuInstallationResolutionProvider {

    private final SettingAssignmentSnapshotRepository assignmentRepository;
    private final OSMetadataRepository osMetadataRepository;
    private final LinuxPasswordHasher hasher;
    private final InstallIsoPolicy installIsoPolicy;

    @Override
    @Transactional(readOnly = true)
    public Optional<InstallResolution<UbuntuInstallTarget>> resolveFor(UUID guestServerId) {
        return assignmentRepository
                .findByGuestServer_IdAndSupersededAtIsNull(guestServerId)
                .flatMap(snapshot -> snapshot.processRequestOf(UbuntuInstallationRequest.class)
                        .map(install -> resolve(install, snapshot.installBlockMoment(), snapshot.processRequestOf(UbuntuOSSettingRequest.class))));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OsSettingPlan> osSettingFor(UUID guestServerId) {
        return assignmentRepository
                .findByGuestServer_IdAndSupersededAtIsNull(guestServerId)
                .flatMap(snapshot -> snapshot.processRequestOf(UbuntuOSSettingRequest.class))
                .map(UbuntuInstallationResolutionProviderImpl::toOsSettingPlan);
    }

    private static OsSettingPlan toOsSettingPlan(UbuntuOSSettingRequest request) {
        return LinuxInstallMaterials.osSettingPlan(request, Optional.empty());   // Ubuntu 는 SELinux 항목이 없다
    }

    private InstallResolution<UbuntuInstallTarget> resolve(UbuntuInstallationRequest request, InstallBlockReason.Moment moment,
                                                           Optional<UbuntuOSSettingRequest> osSetting) {
        return LinuxInstallMaterials.withMedia(request, osMetadataRepository.findById(request.getOsMetadataId()),
                os -> os.getOsName().ubuntuInstallable(),
                installIsoPolicy.blockOf(request, moment),
                (os, media) -> new InstallResolution.Ready<>(new UbuntuInstallTarget(
                        request.getHostname(),
                        request.getTimezone().getTimezone(),
                        request.getTimezone().isUTC(),
                        request.getPartitions().stream().map(p -> LinuxInstallMaterials.partition(p, FileSystem::curtinFsType)).toList(),
                        LinuxInstallMaterials.users(request.getUsers(), hasher),
                        request.isInstallSshServer(),
                        request.sshPasswordLoginOpen(),
                        osSetting.map(UbuntuInstallationResolutionProviderImpl::toOsSettingPlan)), media));
    }
}
