package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.osinstall.InstallPartition;
import com.example.serverprovision.execution.engine.osinstall.InstallBlockReason;
import com.example.serverprovision.execution.engine.rhel.RhelInstallTarget;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.execution.wininstall.vo.WindowsImageName;
import com.example.serverprovision.management.os.entity.OSEnvironment;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.entity.OSPackageGroup;
import com.example.serverprovision.management.os.enums.RhelRelease;
import com.example.serverprovision.management.os.repository.OSEnvironmentRepository;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.management.os.repository.OSPackageGroupRepository;
import com.example.serverprovision.management.os.vo.EnvironmentCode;
import com.example.serverprovision.management.os.vo.PackageGroupCode;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.request.PartitionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RHELInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RootPasswordRequest;
import com.example.serverprovision.provisioning.setting.dto.request.TimezoneRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
import com.example.serverprovision.provisioning.setting.dto.request.WindowsAdministratorPasswordRequest;
import com.example.serverprovision.provisioning.setting.dto.request.WindowsInstallationRequest;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.enums.SizeUnit;
import com.example.serverprovision.provisioning.setting.service.LinuxPasswordHasher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

/** E4-1-b-3 — 활성 스냅숏의 RHEL 설치 payload → kickstart 재료 / 막힘 사유 / 창 밖. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RhelInstallationResolutionProviderImplTest {

    private static final UUID GUEST_ID = UUID.randomUUID();
    private static final String STORED_ROOT_CRYPT = "$6$storedSalt$storedRootCrypt";

    @Mock SettingAssignmentSnapshotRepository assignmentRepository;
    @Mock OSMetadataRepository osMetadataRepository;
    @Mock OSEnvironmentRepository environmentRepository;
    @Mock com.example.serverprovision.management.os.repository.ISORepository isoRepository;
    @Mock OSPackageGroupRepository packageGroupRepository;

    private final LinuxPasswordHasher hasher = new LinuxPasswordHasher();
    private RhelInstallationResolutionProviderImpl provider;

    @BeforeEach
    void setUp() {
        provider = new RhelInstallationResolutionProviderImpl(
                assignmentRepository, osMetadataRepository, environmentRepository, packageGroupRepository, hasher,
                new com.example.serverprovision.provisioning.setting.service.InstallIsoPolicy(isoRepository));
        org.mockito.Mockito.lenient().when(isoRepository.findById(any())).thenReturn(Optional.of(
                com.example.serverprovision.management.os.entity.ISO.builder().id(7L).name("Rocky-9.5-x86_64-dvd.iso").isoPath("/isos/rocky.iso")
                        .isEnabled(true).isDeleted(false).build()));
    }

    private void stubSnapshot(AbstractProcessRequest... requests) {
        SettingAssignmentSnapshot snapshot = mock(SettingAssignmentSnapshot.class);
        given(snapshot.processRequestOf(any())).willAnswer(inv -> {
            Class<?> type = inv.getArgument(0);
            return Arrays.stream(requests).filter(type::isInstance).findFirst();
        });
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST_ID)).willReturn(Optional.of(snapshot));
    }

    /** S23-1 — OS 이름이 메이저를 품는다(ROCKY_LINUX_9). 지원 밖 메이저(7)는 옛 이름 그대로라 해석이 지원 밖으로 본다. */
    private static com.example.serverprovision.management.os.enums.OSName rockyOf(String version) {
        String major = version.split("\\.")[0];
        return java.util.Arrays.stream(com.example.serverprovision.management.os.enums.OSName.values())
                .filter(name -> name.name().equals("ROCKY_LINUX_" + major)).findFirst()
                .orElse(com.example.serverprovision.management.os.enums.OSName.ROCKY_LINUX);
    }

    private void stubOs(String version) {
        OSMetadata os = mock(OSMetadata.class);
        given(os.rhelRelease()).willReturn(RhelRelease.of(rockyOf(version), version));
        given(os.displayName()).willReturn("Rocky Linux " + version);
        org.mockito.Mockito.lenient().when(os.getOsName()).thenReturn(rockyOf(version));
        org.mockito.Mockito.lenient().when(os.getOsVersion()).thenReturn(version);
        given(osMetadataRepository.findById(1L)).willReturn(Optional.of(os));
    }

    private void stubEnvironment() {
        OSEnvironment environment = mock(OSEnvironment.class);
        given(environment.getEnvironmentCode()).willReturn(EnvironmentCode.of("^server-product-environment"));
        given(environmentRepository.findById(12L)).willReturn(Optional.of(environment));
    }

    private void stubGroups(long... presentIds) {
        List<OSPackageGroup> groups = Arrays.stream(presentIds).mapToObj(id -> {
            OSPackageGroup group = mock(OSPackageGroup.class);
            given(group.getId()).willReturn(id);
            given(group.getGroupCode()).willReturn(PackageGroupCode.of(id == 31L ? "development" : "system-tools"));
            return group;
        }).toList();
        given(packageGroupRepository.findAllById(anyIterable())).willReturn(groups);
    }

    private static RHELInstallationRequest rhel(RootPasswordRequest root, List<UserRequest> users, Boolean allowSsh) {
        return new RHELInstallationRequest(1L, 2L, new TimezoneRequest("Asia/Seoul", true),
                List.of(new PartitionRequest("/boot/efi", FileSystem.FAT32, 600L, SizeUnit.MB, false),
                        new PartitionRequest("swap", FileSystem.SWAP, 16L, SizeUnit.GB, false),
                        new PartitionRequest("/", FileSystem.XFS, 0L, SizeUnit.GB, true)),
                root, users, 12L, List.of(32L, 31L), null, allowSsh);
    }

    private static RHELInstallationRequest standard() {
        return rhel(new RootPasswordRequest(null, STORED_ROOT_CRYPT, null, null),
                List.of(new UserRequest("admin", "Plain!23", null, true, null, null),
                        new UserRequest("viewer", null, "$6$v$h", null, null, null)),
                true);
    }

    private RhelInstallTarget ready() {
        Optional<InstallResolution<RhelInstallTarget>> resolution = provider.resolveFor(GUEST_ID);
        assertThat(resolution).containsInstanceOf(InstallResolution.Ready.class);
        return ((InstallResolution.Ready<RhelInstallTarget>) resolution.orElseThrow()).target();
    }

    private InstallResolution.Blocked<RhelInstallTarget> blocked() {
        Optional<InstallResolution<RhelInstallTarget>> resolution = provider.resolveFor(GUEST_ID);
        assertThat(resolution).containsInstanceOf(InstallResolution.Blocked.class);
        return (InstallResolution.Blocked<RhelInstallTarget>) resolution.orElseThrow();
    }

    @Test
    @DisplayName("활성 할당이 없으면 empty")
    void noAssignment_empty() {
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST_ID)).willReturn(Optional.empty());
        assertThat(provider.resolveFor(GUEST_ID)).isEmpty();
    }

    @Test
    @DisplayName("Windows 정의서면 empty(이 계열이 판정할 것이 없다)")
    void windowsDefinition_empty() {
        stubSnapshot(new WindowsInstallationRequest(1L, 2L, new WindowsImageName("Windows Server 2025 SERVERSTANDARD"),
                new WindowsAdministratorPasswordRequest("P@ss", false)));
        assertThat(provider.resolveFor(GUEST_ID)).isEmpty();
    }

    @Test
    @DisplayName("정상 — 저장 해시는 그대로, 옛 평문은 해시, MiB 환산 · FAT32 → efi · grow 0 → 1, 그룹은 정의서 순서")
    void ready_target() {
        stubSnapshot(standard());
        stubOs("10.0");
        stubEnvironment();
        stubGroups(31L, 32L);

        RhelInstallTarget target = ready();

        assertThat(target.release()).isEqualTo(RhelRelease.R10);
        assertThat(target.timezone()).isEqualTo("Asia/Seoul");
        assertThat(target.utc()).isTrue();
        assertThat(target.rootCrypt()).contains(STORED_ROOT_CRYPT);
        assertThat(target.allowSshRoot()).isTrue();
        assertThat(target.users().get(0).sudoer()).isTrue();
        assertThat(target.users().get(0).crypt()).satisfies(crypt -> {
            assertThat(crypt).startsWith("$6$");
            assertThat(LinuxPasswordHasher.matches("Plain!23", crypt)).isTrue();
        });
        assertThat(target.users().get(1).crypt()).isEqualTo("$6$v$h");
        assertThat(target.users().get(1).sudoer()).isFalse();
        assertThat(target.partitions()).containsExactly(
                new InstallPartition("/boot/efi", "efi", 600, false),
                new InstallPartition("swap", "swap", 16384, false),
                new InstallPartition("/", "xfs", 1, true));
        assertThat(target.environmentCode()).isEqualTo("^server-product-environment");
        assertThat(target.groupCodes()).containsExactly("system-tools", "development");
        assertThat(target.kdump()).isTrue();
    }

    @Test
    @DisplayName("root 가 없으면 rootCrypt 가 비고, root SSH 저장값이 없으면 false")
    void ready_rootLocked() {
        stubSnapshot(rhel(null, List.of(new UserRequest("admin", null, "$6$u$h", true, null, null)), null));
        stubOs("9.6");
        stubEnvironment();
        stubGroups(31L, 32L);

        RhelInstallTarget target = ready();

        assertThat(target.rootCrypt()).isEmpty();
        assertThat(target.allowSshRoot()).isFalse();
        assertThat(target.users().get(0).crypt()).contains("$6$u$h");
    }

    @Test
    @DisplayName("OSMetadata 가 사라졌으면 OS_METADATA_MISSING")
    void osMissing() {
        stubSnapshot(standard());
        given(osMetadataRepository.findById(1L)).willReturn(Optional.empty());

        InstallResolution.Blocked<RhelInstallTarget> b = blocked();

        assertThat(b.reason()).isEqualTo(InstallBlockReason.OS_METADATA_MISSING);
        assertThat(b.message()).isEqualTo("정의서의 설치 OS(id 1)를 찾을 수 없습니다.");
    }

    @Test
    @DisplayName("지원 밖 버전이면 UNSUPPORTED_RELEASE(OS 화면 이름)")
    void unsupportedRelease() {
        stubSnapshot(standard());
        stubOs("7.9");

        InstallResolution.Blocked<RhelInstallTarget> b = blocked();

        assertThat(b.reason()).isEqualTo(InstallBlockReason.UNSUPPORTED_RELEASE);
        assertThat(b.message()).isEqualTo("Rocky Linux 7.9 는 설치를 지원하는 OS 로 등록되지 않았습니다. 지원하는 OS 버전 아래에 등록한 ISO 를 정의서에서 골라야 합니다.");
    }

    @Test
    @DisplayName("HF54 — 비밀번호 없는 사용자가 든 옛 할당은 USER_PASSWORD_MISSING 으로 막고 환경 조회까지 가지 않는다")
    void userPasswordMissing() {
        stubSnapshot(rhel(new RootPasswordRequest(null, STORED_ROOT_CRYPT, null, null),
                List.of(new UserRequest("admin", null, "$6$u$h", true, null, null),
                        new UserRequest("viewer", null, null, null, null, null)),
                true));
        stubOs("9.6");

        InstallResolution.Blocked<RhelInstallTarget> b = blocked();

        assertThat(b.reason()).isEqualTo(InstallBlockReason.USER_PASSWORD_MISSING);
        assertThat(b.message()).isEqualTo("정의서에 사용자(viewer)의 비밀번호가 없습니다. 정의서에서 비밀번호를 입력한 뒤 다시 할당해야 합니다.");
        then(environmentRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("HF54 — RHEL 계열은 첫 사용자가 sudo 아니어도 막지 않는다(첫 사용자 sudo 고정은 Debian 계열만)")
    void rhelFirstUserNotSudoIsReady() {
        stubSnapshot(rhel(null, List.of(new UserRequest("viewer", null, "$6$v$h", false, null, null)), null));
        stubOs("9.6");
        stubEnvironment();
        stubGroups(31L, 32L);

        assertThat(ready().users().get(0).sudoer()).isFalse();
    }

    @Test
    @DisplayName("설치 환경 행이 사라졌으면 ENVIRONMENT_MISSING")
    void environmentMissing() {
        stubSnapshot(standard());
        stubOs("9.6");
        given(environmentRepository.findById(12L)).willReturn(Optional.empty());

        InstallResolution.Blocked<RhelInstallTarget> b = blocked();

        assertThat(b.reason()).isEqualTo(InstallBlockReason.ENVIRONMENT_MISSING);
        assertThat(b.message()).isEqualTo("설치 환경(id 12)을 카탈로그에서 찾을 수 없습니다.");
    }

    @Test
    @DisplayName("패키지 그룹 행이 사라졌으면 처음 못 찾은 id 로 PACKAGE_GROUP_MISSING")
    void packageGroupMissing() {
        stubSnapshot(standard());
        stubOs("9.6");
        stubEnvironment();
        stubGroups(31L);

        InstallResolution.Blocked<RhelInstallTarget> b = blocked();

        assertThat(b.reason()).isEqualTo(InstallBlockReason.PACKAGE_GROUP_MISSING);
        assertThat(b.message()).isEqualTo("추가 패키지 그룹(id 32)을 카탈로그에서 찾을 수 없습니다.");
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("E4-1-b-7 osSettingFor — 스냅숏의 RHEL OS 설정을 목표로 푼다(SELinux enum · 서비스 지시 · 패키지 · 스크립트 순서)")
    void osSettingFor_resolvesPlan() {
        stubSnapshot(new com.example.serverprovision.provisioning.setting.dto.request.RHELOSSettingRequest(1L, "permissive",
                java.util.List.of(new com.example.serverprovision.provisioning.setting.dto.request.ServiceDirectiveRequest("firewalld",
                        com.example.serverprovision.provisioning.setting.enums.ServiceAction.DISABLE)),
                java.util.List.of("vim"),
                java.util.List.of(new com.example.serverprovision.provisioning.setting.dto.request.OsSettingScriptRequest("a.sh", "echo a\r\n"),
                        new com.example.serverprovision.provisioning.setting.dto.request.OsSettingScriptRequest("b.sh", "echo b"))));

        var plan = provider.osSettingFor(GUEST_ID).orElseThrow();

        assertThat(plan.selinux()).contains(com.example.serverprovision.execution.engine.osinstall.ossetting.SelinuxMode.PERMISSIVE);
        assertThat(plan.services()).containsExactly(new com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceDirective(
                "firewalld", com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceIntent.DISABLE));
        assertThat(plan.packages()).containsExactly("vim");
        assertThat(plan.scripts()).extracting("fileName", "content")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("a.sh", "echo a\n"), org.assertj.core.groups.Tuple.tuple("b.sh", "echo b"));
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("E4-1-b-7 osSettingFor — OS 설정 단계가 없으면 비어 있다")
    void osSettingFor_emptyWithoutStep() {
        stubSnapshot();

        assertThat(provider.osSettingFor(GUEST_ID)).isEmpty();
    }
}
