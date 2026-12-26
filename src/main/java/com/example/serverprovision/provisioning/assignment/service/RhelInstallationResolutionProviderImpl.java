package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.osinstall.InstallBlockReason;
import com.example.serverprovision.execution.engine.osinstall.InstallMedia;
import com.example.serverprovision.execution.engine.rhel.RhelInstallTarget;
import com.example.serverprovision.execution.engine.rhel.RhelInstallationResolutionProvider;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.management.os.entity.OSPackageGroup;
import com.example.serverprovision.management.os.enums.RhelRelease;
import com.example.serverprovision.management.os.repository.OSEnvironmentRepository;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.management.os.repository.OSPackageGroupRepository;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan;
import com.example.serverprovision.execution.engine.osinstall.ossetting.SelinuxMode;
import com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceDirective;
import com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceIntent;
import com.example.serverprovision.execution.engine.osinstall.ossetting.UserScript;
import com.example.serverprovision.provisioning.setting.dto.request.RHELOSSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RHELInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RootPasswordRequest;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.service.InstallIsoPolicy;
import com.example.serverprovision.provisioning.setting.service.LinuxPasswordHasher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * RHEL 설치 목표 공급(E4-1-b-3) — 활성 스냅샷의 RHEL 설치 payload 를 kickstart 재료로 해석한다
 * ({@code WindowsInstallationResolutionProviderImpl} 옆 같은 역전 자리). 비밀번호는 crypt 로만 넘기고(옛 평문 저장본은
 * 여기서 해시), 환경 · 그룹 id 는 카탈로그 코드로, 파티션은 kickstart 토큰과 MiB 로 바꾼다. 카탈로그에서 사라진 대상은
 * 막힘 사유로 돌려준다.
 */
@Component
@RequiredArgsConstructor
public class RhelInstallationResolutionProviderImpl implements RhelInstallationResolutionProvider {

    private final SettingAssignmentSnapshotRepository assignmentRepository;
    private final OSMetadataRepository osMetadataRepository;
    private final OSEnvironmentRepository environmentRepository;
    private final OSPackageGroupRepository packageGroupRepository;
    private final LinuxPasswordHasher hasher;
    private final InstallIsoPolicy installIsoPolicy;

    @Override
    @Transactional(readOnly = true)
    public Optional<InstallResolution<RhelInstallTarget>> resolveFor(UUID guestServerId) {
        return assignmentRepository
                .findByGuestServer_IdAndSupersededAtIsNull(guestServerId)
                .flatMap(snapshot -> snapshot.processRequestOf(RHELInstallationRequest.class)
                        .map(install -> resolve(install, snapshot.installBlockMoment(), snapshot.processRequestOf(RHELOSSettingRequest.class))));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OsSettingPlan> osSettingFor(UUID guestServerId) {
        return assignmentRepository
                .findByGuestServer_IdAndSupersededAtIsNull(guestServerId)
                .flatMap(snapshot -> snapshot.processRequestOf(RHELOSSettingRequest.class))
                .map(RhelInstallationResolutionProviderImpl::toOsSettingPlan);
    }

    private InstallResolution<RhelInstallTarget> resolve(RHELInstallationRequest request, InstallBlockReason.Moment moment,
                                                         Optional<RHELOSSettingRequest> osSetting) {
        return LinuxInstallMaterials.withMedia(request, osMetadataRepository.findById(request.getOsMetadataId()),
                os -> os.rhelRelease().isPresent(),
                installIsoPolicy.blockOf(request, moment),
                (os, media) -> resolveCatalog(request, osSetting, os.rhelRelease().orElseThrow(), media));
    }

    /** 앞 단계를 지난 뒤 — 환경 · 그룹 id 를 카탈로그 코드로 바꾸고, 사라진 것이 있으면 막는다. */
    private InstallResolution<RhelInstallTarget> resolveCatalog(RHELInstallationRequest request, Optional<RHELOSSettingRequest> osSetting,
                                                                RhelRelease release, InstallMedia media) {
        Optional<String> environmentCode = environmentRepository.findById(request.getEnvironmentId())
                .map(environment -> environment.getEnvironmentCode().getValue());
        if (environmentCode.isEmpty()) {
            return new InstallResolution.Blocked<RhelInstallTarget>(InstallBlockReason.ENVIRONMENT_MISSING, String.valueOf(request.getEnvironmentId()));
        }
        Map<Long, String> groupCodes = packageGroupRepository.findAllById(request.getPackageGroupIds()).stream()
                .collect(Collectors.toMap(OSPackageGroup::getId, group -> group.getGroupCode().getValue()));
        List<String> orderedGroupCodes = new ArrayList<>();
        for (Long groupId : request.getPackageGroupIds()) {
            String code = groupCodes.get(groupId);
            if (code == null) {
                return new InstallResolution.Blocked<RhelInstallTarget>(InstallBlockReason.PACKAGE_GROUP_MISSING, String.valueOf(groupId));
            }
            orderedGroupCodes.add(code);
        }
        return new InstallResolution.Ready<RhelInstallTarget>(new RhelInstallTarget(
                release,
                request.getTimezone().getTimezone(),
                request.getTimezone().isUTC(),
                request.getPartitions().stream().map(p -> LinuxInstallMaterials.partition(p, FileSystem::kickstartFsType)).toList(),
                rootCrypt(request.getRootPassword()),
                Boolean.TRUE.equals(request.getAllowSshRoot()),
                LinuxInstallMaterials.users(request.getUsers(), hasher),
                environmentCode.get(),
                orderedGroupCodes,
                request.isKDumpEnabled(),
                osSetting.map(RhelInstallationResolutionProviderImpl::toOsSettingPlan)),
                media);
    }

    private Optional<String> rootCrypt(RootPasswordRequest root) {
        return Optional.ofNullable(root).flatMap(RootPasswordRequest::credential).map(password -> password.toCrypt(hasher));
    }

    /** 계약의 SELinux 모드는 저장 검증(패턴)을 지났으므로 읽지 못하면 데이터 손상이다. */
    private static OsSettingPlan toOsSettingPlan(RHELOSSettingRequest request) {
        SelinuxMode selinux = SelinuxMode.of(request.getSelinuxMode())
                .orElseThrow(() -> new IllegalStateException("SELinux 모드를 읽을 수 없습니다: " + request.getSelinuxMode()));
        return LinuxInstallMaterials.osSettingPlan(request, Optional.of(selinux));
    }
}
