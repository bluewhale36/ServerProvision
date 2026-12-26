package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.provisioning.setting.dto.request.PartitionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.TimezoneRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UbuntuInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.enums.SizeUnit;
import com.example.serverprovision.provisioning.setting.exception.InvalidPartitionException;
import com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * U2-3-1 — Debian 계열: 리눅스 공통 파티션 규칙 공유 + identity 사용자 필수(root 잠금 기본).
 */
class DebianInstallationFamilyInspectorTest {


    private final DebianInstallationFamilyInspector inspector = new DebianInstallationFamilyInspector();

    private static List<PartitionRequest> standardPartitions() {
        return List.of(
                new PartitionRequest("/boot/efi", FileSystem.FAT32, 1L, SizeUnit.GB, false),
                new PartitionRequest("/boot", FileSystem.EXT4, 1L, SizeUnit.GB, false),
                new PartitionRequest("swap", FileSystem.SWAP, 16L, SizeUnit.GB, false),
                new PartitionRequest("/", FileSystem.EXT4, 0L, SizeUnit.GB, true));
    }

    private static UbuntuInstallationRequest ubuntu(List<PartitionRequest> partitions, List<UserRequest> users) {
        return new UbuntuInstallationRequest(1L, 100L,
                new TimezoneRequest("Asia/Seoul", true), partitions, users, "node-01", null, null);
    }

    private static List<UserRequest> oneUser() {
        return List.of(new UserRequest("admin", "user-pw-1", null, true, false, false));
    }

    @Test
    @DisplayName("파티션 규칙 공유 — swap 행 fs 불일치 400 · FAT32 는 /boot/efi 허용 · 표준 세트 통과")
    void partitionRules_shared() {
        List<PartitionRequest> swapWrongFs = standardPartitions().stream()
                .map(part -> part.getMountPoint().equals("swap")
                        ? new PartitionRequest("swap", FileSystem.EXT4, 16L, SizeUnit.GB, false) : part)
                .toList();
        assertThatThrownBy(() -> inspector.validateReferences(ubuntu(swapWrongFs, oneUser())))
                .isInstanceOf(InvalidPartitionException.class);

        assertThatCode(() -> inspector.validateReferences(ubuntu(standardPartitions(), oneUser())))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("identity 사용자 필수 — 사용자 0명 → 400 field=users (root 잠금 기본, 사용자 확정)")
    void userRequired() {
        assertThatThrownBy(() -> inspector.validateReferences(ubuntu(standardPartitions(), List.of())))
                .isInstanceOf(InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "users");
    }

    @Test
    @DisplayName("HF54 — 비밀번호 없는 사용자와 sudo 아닌 첫 사용자는 400 field=users(옛 CV-6 의 두 경우를 새 규칙이 먼저 막는다)")
    void loginSudoerRequired() {
        assertThatThrownBy(() -> inspector.validateReferences(ubuntu(standardPartitions(),
                List.of(new UserRequest("admin", null, null, true, null, false)))))
                .isInstanceOf(InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "users")
                .hasMessage("사용자(admin)의 비밀번호를 입력해야 합니다.");
        assertThatThrownBy(() -> inspector.validateReferences(ubuntu(standardPartitions(),
                List.of(new UserRequest("ops", "user-pw-1", null, false, null, false)))))
                .isInstanceOf(InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "users")
                .hasMessage("Ubuntu 설치의 첫 사용자(ops)는 sudo 권한이 있어야 합니다.");
        assertThatCode(() -> inspector.validateReferences(ubuntu(standardPartitions(), List.of(
                new UserRequest("admin", "user-pw-1", null, true, null, false),
                new UserRequest("ops", "user-pw-2", null, false, null, false)))))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("교차 검증 CV-5 — 같은 사용자 이름 · root 이름 · 같은 마운트 포인트는 400 (swap 은 여럿이어도 통과)")
    void duplicatesRejected() {
        assertThatThrownBy(() -> inspector.validateReferences(ubuntu(standardPartitions(), List.of(
                new UserRequest("admin", "user-pw-1", null, true, null, false),
                new UserRequest("admin", null, null, false, null, false)))))
                .isInstanceOf(InvalidUserAccessException.class);
        assertThatThrownBy(() -> inspector.validateReferences(ubuntu(standardPartitions(), List.of(
                new UserRequest("admin", "user-pw-1", null, true, null, false),
                new UserRequest("root", null, null, false, null, false)))))
                .isInstanceOf(InvalidUserAccessException.class);
        List<PartitionRequest> twoRoots = new java.util.ArrayList<>(standardPartitions());
        twoRoots.add(new PartitionRequest("/", FileSystem.EXT4, 10L, SizeUnit.GB, false));
        assertThatThrownBy(() -> inspector.validateReferences(ubuntu(twoRoots, oneUser())))
                .isInstanceOf(InvalidPartitionException.class)
                .hasMessageContaining("(/)");
        List<PartitionRequest> twoSwaps = new java.util.ArrayList<>(standardPartitions());
        twoSwaps.add(new PartitionRequest("swap", FileSystem.SWAP, 4L, SizeUnit.GB, false));
        assertThatCode(() -> inspector.validateReferences(ubuntu(twoSwaps, oneUser()))).doesNotThrowAnyException();
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("E4-1-c-4 차단 해제 — 판 상수(22.04 · 24.04)는 설치할 수 있고, 사유 문장은 지원 판을 카탈로그에서 읽는다")
    void installBlockReason_releaseConstants() {
        DebianInstallationFamilyInspector inspector = new DebianInstallationFamilyInspector();
        assertThat(inspector.installBlockReason(osOf(com.example.serverprovision.management.os.enums.OSName.UBUNTU_24_04))).isNull();
        assertThat(inspector.installBlockReason(osOf(com.example.serverprovision.management.os.enums.OSName.UBUNTU_22_04))).isNull();
        assertThat(inspector.installBlockReason(osOf(com.example.serverprovision.management.os.enums.OSName.UBUNTU)))
                .isEqualTo("Ubuntu 22.04, 24.04 만 설치할 수 있습니다.");
    }

    private static com.example.serverprovision.management.os.entity.OSMetadata osOf(
            com.example.serverprovision.management.os.enums.OSName name) {
        return com.example.serverprovision.management.os.entity.OSMetadata.builder().osName(name).osVersion("24.04").build();
    }
}
