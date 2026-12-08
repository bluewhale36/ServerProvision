package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.osinstall.InstallBlockReason;
import com.example.serverprovision.execution.engine.osinstall.InstallPartition;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallTarget;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.request.PartitionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.TimezoneRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UbuntuInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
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
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** E4-1-c-3 — 활성 스냅숏의 Ubuntu 설치 payload → autoinstall 재료 / 막힘 사유 / 창 밖. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UbuntuInstallationResolutionProviderImplTest {

    private static final UUID GUEST_ID = UUID.randomUUID();
    private static final String STORED_CRYPT = "$6$storedSalt$storedUserCrypt";

    @Mock SettingAssignmentSnapshotRepository assignmentRepository;
    @Mock OSMetadataRepository osMetadataRepository;

    private UbuntuInstallationResolutionProviderImpl provider;

    @BeforeEach
    void setUp() {
        provider = new UbuntuInstallationResolutionProviderImpl(assignmentRepository, osMetadataRepository, new LinuxPasswordHasher());
    }

    private void stubSnapshot(AbstractProcessRequest... requests) {
        SettingAssignmentSnapshot snapshot = mock(SettingAssignmentSnapshot.class);
        given(snapshot.processRequestOf(any())).willAnswer(inv -> {
            Class<?> type = inv.getArgument(0);
            return Arrays.stream(requests).filter(type::isInstance).findFirst();
        });
        given(assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(GUEST_ID)).willReturn(Optional.of(snapshot));
    }

    private void stubOs(OSName name, String version) {
        OSMetadata os = mock(OSMetadata.class);
        given(os.getOsName()).willReturn(name);
        given(os.getOsVersion()).willReturn(version);
        given(os.displayName()).willReturn("Ubuntu " + version);
        given(osMetadataRepository.findById(4L)).willReturn(Optional.of(os));
    }

    private static UbuntuInstallationRequest ubuntu(Long isoId, Boolean installSsh, Boolean allowPw) {
        return new UbuntuInstallationRequest(4L, isoId, new TimezoneRequest("Asia/Seoul", false),
                List.of(new PartitionRequest("/boot/efi", FileSystem.FAT32, 1L, SizeUnit.GB, false),
                        new PartitionRequest("swap", FileSystem.SWAP, 4L, SizeUnit.GB, false),
                        new PartitionRequest("/", FileSystem.EXT4, 0L, SizeUnit.GB, true)),
                List.of(new UserRequest("ops", null, STORED_CRYPT, true, null, null),
                        new UserRequest("dev", "Plain!23", null, false, null, null)),
                "ubuntu-node-01", installSsh, allowPw);
    }

    @SuppressWarnings("unchecked")
    private InstallResolution.Ready<UbuntuInstallTarget> ready() {
        Optional<InstallResolution<UbuntuInstallTarget>> resolution = provider.resolveFor(GUEST_ID);
        assertThat(resolution).containsInstanceOf(InstallResolution.Ready.class);
        return (InstallResolution.Ready<UbuntuInstallTarget>) resolution.orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private InstallResolution.Blocked<UbuntuInstallTarget> blocked() {
        Optional<InstallResolution<UbuntuInstallTarget>> resolution = provider.resolveFor(GUEST_ID);
        assertThat(resolution).containsInstanceOf(InstallResolution.Blocked.class);
        return (InstallResolution.Blocked<UbuntuInstallTarget>) resolution.orElseThrow();
    }

    @Test
    @DisplayName("Ready: 호스트명 · 시간대 · 파티션(curtin 형식 · MiB) · 사용자(crypt) · OpenSSH 를 옮기고 매체를 함께 낸다")
    void ready_translatesDefinition() {
        stubSnapshot(ubuntu(40L, true, false));
        stubOs(OSName.UBUNTU_24_04, "24.04.1");

        InstallResolution.Ready<UbuntuInstallTarget> ready = ready();
        UbuntuInstallTarget target = ready.target();
        assertThat(target.hostname()).isEqualTo("ubuntu-node-01");
        assertThat(target.utc()).isFalse();
        assertThat(target.partitions()).containsExactly(
                new InstallPartition("/boot/efi", "fat32", 1024, false),
                new InstallPartition("swap", "swap", 4096, false),
                new InstallPartition("/", "ext4", 1, true));
        assertThat(target.identity().name()).isEqualTo("ops");
        assertThat(target.identity().crypt()).contains(STORED_CRYPT);
        assertThat(target.additionalUsers().get(0).crypt()).hasValueSatisfying(c -> assertThat(c).startsWith("$6$").doesNotContain("Plain"));
        assertThat(target.installSshServer()).isTrue();
        assertThat(target.sshPasswordLogin()).isFalse();
        assertThat(ready.media().isoId()).isEqualTo(40L);
        assertThat(ready.media().osName()).isEqualTo(OSName.UBUNTU_24_04);
    }

    @Test
    @DisplayName("OpenSSH 서버를 설치하지 않으면 비밀번호 로그인은 열리지 않는다")
    void ready_noSshServer_closesPasswordLogin() {
        stubSnapshot(ubuntu(40L, false, true));
        stubOs(OSName.UBUNTU_22_04, "22.04.5");
        assertThat(ready().target().sshPasswordLogin()).isFalse();
    }

    @Test
    @DisplayName("막힘: OS 메타데이터 없음 · 옛 Ubuntu(판 상수 아님) · ISO 없음")
    void blocked_reasons() {
        stubSnapshot(ubuntu(40L, true, true));
        assertThat(blocked().reason()).isEqualTo(InstallBlockReason.OS_METADATA_MISSING);

        stubOs(OSName.UBUNTU, "24.04");
        assertThat(blocked().reason()).isEqualTo(InstallBlockReason.UNSUPPORTED_RELEASE);

        stubSnapshot(ubuntu(null, true, true));
        stubOs(OSName.UBUNTU_24_04, "24.04.1");
        assertThat(blocked().reason()).isEqualTo(InstallBlockReason.ISO_NOT_SELECTED);
    }

    @Test
    @DisplayName("창 밖: 활성 할당이 없거나 Ubuntu 설치 단계가 없으면 empty")
    void outOfScope_empty() {
        assertThat(provider.resolveFor(GUEST_ID)).isEmpty();
        stubSnapshot();
        assertThat(provider.resolveFor(GUEST_ID)).isEmpty();
    }

    private static com.example.serverprovision.provisioning.setting.dto.request.UbuntuOSSettingRequest ubuntuOsSetting() {
        return new com.example.serverprovision.provisioning.setting.dto.request.UbuntuOSSettingRequest(1L,
                List.of(new com.example.serverprovision.provisioning.setting.dto.request.ServiceDirectiveRequest("ufw",
                        com.example.serverprovision.provisioning.setting.enums.ServiceAction.DISABLE)),
                List.of("vim"),
                List.of(new com.example.serverprovision.provisioning.setting.dto.request.OsSettingScriptRequest("a.sh", "echo a\r\n")));
    }

    @Test
    @DisplayName("E4-1-c-6 OS 설정 단계가 있으면 목표에 SELinux 없는 계획이 실리고, osSettingFor 도 같은 계획을 준다")
    void osSetting_resolvesPlanWithoutSelinux() {
        stubSnapshot(ubuntu(40L, true, true), ubuntuOsSetting());
        stubOs(OSName.UBUNTU_24_04, "24.04.1");

        var plan = ready().target().osSetting().orElseThrow();

        assertThat(plan.selinux()).isEmpty();
        assertThat(plan.services()).containsExactly(new com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceDirective(
                "ufw", com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceIntent.DISABLE));
        assertThat(plan.packages()).containsExactly("vim");
        assertThat(plan.scripts()).singleElement().extracting("content").isEqualTo("echo a\n");
        assertThat(provider.osSettingFor(GUEST_ID)).contains(plan);
    }

    @Test
    @DisplayName("E4-1-c-6 OS 설정 단계가 없으면 목표의 OS 설정과 osSettingFor 가 비어 있다")
    void osSetting_emptyWithoutStep() {
        stubSnapshot(ubuntu(40L, true, true));
        stubOs(OSName.UBUNTU_24_04, "24.04.1");

        assertThat(ready().target().osSetting()).isEmpty();
        assertThat(provider.osSettingFor(GUEST_ID)).isEmpty();
    }
}
