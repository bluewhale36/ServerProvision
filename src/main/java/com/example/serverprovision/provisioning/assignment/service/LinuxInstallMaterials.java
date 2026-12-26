package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.osinstall.InstallBlockReason;
import com.example.serverprovision.execution.engine.osinstall.InstallMedia;
import com.example.serverprovision.execution.engine.osinstall.InstallPartition;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.execution.engine.osinstall.InstallUser;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan;
import com.example.serverprovision.execution.engine.osinstall.ossetting.SelinuxMode;
import com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceDirective;
import com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceIntent;
import com.example.serverprovision.execution.engine.osinstall.ossetting.UserScript;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.provisioning.setting.dto.request.LinuxInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.LinuxOSSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.PartitionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.example.serverprovision.provisioning.setting.service.LinuxPasswordHasher;
import com.example.serverprovision.provisioning.setting.service.reference.os.LinuxAccountRules;

import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 리눅스 정의서의 해석 앞 단계와 사용자 · 파티션을 설치 재료로 옮기는 한 곳. RHEL(kickstart)과 Ubuntu(autoinstall) 해석이 함께 쓴다(E4-1-c-3).
 * 비밀번호는 SHA-512 crypt 로만 넘기고(옛 평문 저장본은 여기서 해시), 파티션 형식 이름은 계열마다 다른 표를 받는다.
 */
final class LinuxInstallMaterials {

    private LinuxInstallMaterials() {
    }

    /**
     * 두 계열 해석의 앞 단계 — OS 메타가 없거나, 계열이 지원하는 판이 아니거나, ISO 를 쓸 수 없거나, 사용자가 계정 규칙을 어기면 막힘이고,
     * 아니면 그 OS 의 설치 매체와 함께 계열 해석으로 넘긴다.
     *
     * @param supported 계열이 설치할 수 있는 판인가(RHEL = rhelRelease 있음, Ubuntu = ubuntuInstallable)
     * @param isoBlock  고른 ISO 를 쓸 수 없는 까닭({@code InstallIsoPolicy}). 쓸 수 있으면 비어 있다
     */
    static <T> InstallResolution<T> withMedia(LinuxInstallationRequest request, Optional<OSMetadata> os, Predicate<OSMetadata> supported,
                                              Optional<InstallResolution.Blocked<T>> isoBlock,
                                              BiFunction<OSMetadata, InstallMedia, InstallResolution<T>> resolver) {
        if (os.isEmpty()) {
            return new InstallResolution.Blocked<>(InstallBlockReason.OS_METADATA_MISSING, String.valueOf(request.getOsMetadataId()));
        }
        OSMetadata found = os.get();
        if (!supported.test(found)) {
            return new InstallResolution.Blocked<>(InstallBlockReason.UNSUPPORTED_RELEASE, found.displayName());
        }
        if (isoBlock.isPresent()) {
            return isoBlock.get();
        }
        Optional<InstallResolution<T>> accountBlock = accountBlock(request.getUsers(), OSFamily.of(found.getOsName()));
        if (accountBlock.isPresent()) {
            return accountBlock.get();
        }
        return resolver.apply(found, new InstallMedia(request.getIsoId(), found.getOsName(), found.getOsVersion(), found.displayName()));
    }

    /**
     * HF54 전에 저장해 할당한 정의서의 안전망. 저장 검사와 같은 규칙({@link LinuxAccountRules})으로 비밀번호 없는 사용자와 sudo 아닌 첫 사용자를
     * 막는다. 그대로 설치하면 Ubuntu 22.04 에서 빈 비밀번호의 관리자 계정이 생긴다.
     */
    private static <T> Optional<InstallResolution<T>> accountBlock(List<UserRequest> users, OSFamily family) {
        Optional<InstallResolution<T>> missing = LinuxAccountRules.firstWithoutStoredPassword(users)
                .map(user -> new InstallResolution.Blocked<>(InstallBlockReason.USER_PASSWORD_MISSING, user.getUsername()));
        if (missing.isPresent()) {
            return missing;
        }
        return LinuxAccountRules.firstUserLackingSudo(users, family)
                .map(user -> new InstallResolution.Blocked<>(InstallBlockReason.FIRST_USER_NOT_SUDO, user.getUsername()));
    }

    /** 앞 단계({@link #withMedia})가 계정 규칙을 통과시킨 사용자만 받는다. 그래서 비밀번호가 늘 있다. */
    static List<InstallUser> users(List<UserRequest> users, LinuxPasswordHasher hasher) {
        if (users == null) {
            return List.of();
        }
        return users.stream()
                .map(user -> new InstallUser(
                        user.getUsername(),
                        user.credential().orElseThrow().toCrypt(hasher),
                        user.isGrantedSudo()))
                .toList();
    }

    /** 정의서의 OS 설정 단계를 설치 설정 재료로(E4-1-b-7, E4-1-c-6 에서 공통으로). SELinux 는 RHEL 만 넘긴다. */
    static OsSettingPlan osSettingPlan(LinuxOSSettingRequest request, Optional<SelinuxMode> selinux) {
        return new OsSettingPlan(selinux,
                request.getServices().stream()
                        .map(service -> new ServiceDirective(service.name(), ServiceIntent.valueOf(service.action().name())))
                        .toList(),
                request.getAdditionalPackages(),
                request.getScripts().stream().map(script -> new UserScript(script.fileName(), script.content())).toList());
    }

    /** MiB = 크기 × 단위 계수. grow 이고 크기 0 이면 1(kickstart --size=1 --grow). */
    static InstallPartition partition(PartitionRequest partition, Function<FileSystem, String> fsType) {
        long mib = partition.getSize() * partition.getSizeUnit().getToMBFactor();
        return new InstallPartition(
                partition.getMountPoint(),
                fsType.apply(partition.getFileSystem()),
                partition.isGrow() && mib == 0 ? 1 : mib,
                partition.isGrow());
    }
}
