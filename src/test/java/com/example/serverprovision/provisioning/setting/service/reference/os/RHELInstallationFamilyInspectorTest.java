package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.management.os.entity.OSEnvironment;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.entity.OSPackageGroup;
import com.example.serverprovision.management.os.repository.ISORepository;
import com.example.serverprovision.provisioning.setting.dto.request.PartitionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RHELInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RootPasswordRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
import com.example.serverprovision.provisioning.setting.dto.request.TimezoneRequest;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.enums.SizeUnit;
import com.example.serverprovision.provisioning.setting.exception.InvalidEnvironmentSelectionException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * U2-3-1 CP4 — RHEL 계열 검사기: 환경-그룹 정합(comps.xml 관계) 케이스 이동분.
 */
@ExtendWith(MockitoExtension.class)
class RHELInstallationFamilyInspectorTest {


    @Mock ISORepository isoRepository;
    @InjectMocks RHELInstallationFamilyInspector inspector;

    /** 필수 마운트 4종을 채운 표준 세트 — 파티션 규칙과 무관한 테스트가 그 규칙에 걸리지 않게 한다. */
    private static List<PartitionRequest> standardPartitions() {
        return List.of(
                new PartitionRequest("/boot/efi", FileSystem.EFI, 1L, SizeUnit.GB, false),
                new PartitionRequest("/boot", FileSystem.EXT4, 1L, SizeUnit.GB, false),
                new PartitionRequest("swap", FileSystem.SWAP, 16L, SizeUnit.GB, false),
                new PartitionRequest("/", FileSystem.EXT4, 0L, SizeUnit.GB, true));
    }

    private static RHELInstallationRequest rhel(Long osMetadataId, Long environmentId, List<Long> groupIds) {
        return rhelWithPartitions(osMetadataId, environmentId, groupIds, standardPartitions());
    }

    private static RHELInstallationRequest rhelWithPartitions(
            Long osMetadataId, Long environmentId, List<Long> groupIds, List<PartitionRequest> partitions) {
        // rootPassword 를 채워 접근성 규칙(NO_ACCESSIBLE_USER)과 무관한 테스트를 통과시킨다.
        return new RHELInstallationRequest(
                osMetadataId, 100L,
                new TimezoneRequest("Asia/Seoul", true),
                partitions,
                new RootPasswordRequest("root-pw-1", null, false, false),
                List.of(), environmentId, groupIds, true, null);
    }

    /** 표준 세트에서 특정 마운트 행 하나를 교체한 변형. */
    private static List<PartitionRequest> withReplaced(String mountPoint, PartitionRequest replacement) {
        return standardPartitions().stream()
                .map(part -> part.getMountPoint().equals(mountPoint) ? replacement : part)
                .toList();
    }

    /** ISO 스텁 — 제공 환경 1개(envId, 허용 그룹 envGroupIds) + ISO 제공 그룹(providedIds). */
    private void stubIso(Long isoId, Long envId, List<Long> envGroupIds, List<Long> providedIds) {
        stubIso(isoId, envId, envGroupIds, providedIds, List.of());
    }

    /** U13 — 사용자 표시 그룹(visibleIds)을 더한 스텁. */
    private void stubIso(Long isoId, Long envId, List<Long> envGroupIds, List<Long> providedIds, List<Long> visibleIds) {
        stubIso(isoId, envId, envGroupIds, providedIds, visibleIds, List.of());
    }

    /** U13 추가 수정 — 환경에 늘 깔리는 그룹(mandatoryIds)까지 더한 스텁. 허용 판정은 실제 도메인 메서드 ISO.selectableGroupIds 가 한다. */
    private void stubIso(Long isoId, Long envId, List<Long> envGroupIds, List<Long> providedIds, List<Long> visibleIds,
                         List<Long> mandatoryIds) {
        var iso = Mockito.mock(com.example.serverprovision.management.os.entity.ISO.class);
        OSEnvironment env = Mockito.mock(OSEnvironment.class);
        Mockito.lenient().when(env.getId()).thenReturn(envId);
        // 주의: 스터빙 인자 안에서 group() 을 호출하면 중첩 스터빙 — 반드시 선생성 후 전달.
        List<OSPackageGroup> envGroups = envGroupIds.stream().map(id -> group(id, visibleIds.contains(id))).toList();
        List<OSPackageGroup> provided = providedIds.stream().map(id -> group(id, visibleIds.contains(id))).toList();
        List<OSPackageGroup> mandatory = mandatoryIds.stream().map(id -> envGroups.get(envGroupIds.indexOf(id))).toList();
        Mockito.lenient().when(env.getGroups()).thenReturn(envGroups);
        Mockito.lenient().when(env.getMandatoryGroups()).thenReturn(mandatory);
        Mockito.lenient().when(iso.getProvidedEnvironments()).thenReturn(List.of(env));
        Mockito.lenient().when(iso.getProvidedPackageGroups()).thenReturn(provided);
        Mockito.lenient().when(iso.selectableGroupIds(env)).thenCallRealMethod();
        given(isoRepository.findById(isoId)).willReturn(Optional.of(iso));
    }

    private OSPackageGroup group(Long id, boolean userVisible) {
        OSPackageGroup g = Mockito.mock(OSPackageGroup.class);
        Mockito.lenient().when(g.getId()).thenReturn(id);
        Mockito.lenient().when(g.isUserVisible()).thenReturn(userVisible);
        return g;
    }

    @Test
    @DisplayName("파티션 규칙 — 고정 fs 불일치·예약/NTFS 오용·필수 마운트 누락·size·grow (legacy 이관 전체)")
    void partitionRules_enforced() {
        var ipe = com.example.serverprovision.provisioning.setting.exception.InvalidPartitionException.class;
        // /boot/efi 허용 집합(EFI/FAT32) 밖
        assertThatThrownBy(() -> inspector.validateReferences(rhelWithPartitions(1L, 6L, List.of(),
                withReplaced("/boot/efi", new PartitionRequest("/boot/efi", FileSystem.XFS, 1L, SizeUnit.GB, false)))))
                .isInstanceOf(ipe).hasFieldOrPropertyWithValue("fieldName", "partitions");
        // 예약 fs(SWAP) / 차단 fs(NTFS) 를 일반 마운트포인트에
        java.util.List<PartitionRequest> withData = new java.util.ArrayList<>(standardPartitions());
        withData.add(new PartitionRequest("/data", FileSystem.SWAP, 1L, SizeUnit.GB, false));
        assertThatThrownBy(() -> inspector.validateReferences(rhelWithPartitions(1L, 6L, List.of(), withData)))
                .isInstanceOf(ipe);
        java.util.List<PartitionRequest> withNtfs = new java.util.ArrayList<>(standardPartitions());
        withNtfs.add(new PartitionRequest("/data", FileSystem.NTFS, 1L, SizeUnit.GB, false));
        assertThatThrownBy(() -> inspector.validateReferences(rhelWithPartitions(1L, 6L, List.of(), withNtfs)))
                .isInstanceOf(ipe);
        // 필수 마운트 누락 (swap 없음 — legacy MISSING_MANDATORY_MOUNT_POINTS)
        assertThatThrownBy(() -> inspector.validateReferences(rhelWithPartitions(1L, 6L, List.of(),
                standardPartitions().stream().filter(part -> !part.getMountPoint().equals("swap")).toList())))
                .isInstanceOf(ipe).hasMessageContaining("swap");
        // grow 아님 + size 0 (legacy INVALID_PARTITION_SIZE)
        assertThatThrownBy(() -> inspector.validateReferences(rhelWithPartitions(1L, 6L, List.of(),
                withReplaced("/boot", new PartitionRequest("/boot", FileSystem.EXT4, 0L, SizeUnit.GB, false)))))
                .isInstanceOf(ipe).hasMessageContaining("/boot");
        // grow 2개 — 파티션이 놓이는 OS 영역 볼륨이 하나라 grow 도 하나(U4-1-3 D3, 구 '같은 디스크' 조건 제거)
        java.util.List<PartitionRequest> doubleGrow = new java.util.ArrayList<>(standardPartitions());
        doubleGrow.add(new PartitionRequest("/data", FileSystem.EXT4, 0L, SizeUnit.GB, true));
        assertThatThrownBy(() -> inspector.validateReferences(rhelWithPartitions(1L, 6L, List.of(), doubleGrow)))
                .isInstanceOf(ipe).hasMessageContaining("grow 파티션은 하나만").hasFieldOrPropertyWithValue("fieldName", "partitions");
    }

    @Test
    @DisplayName("접근성 규칙(legacy NO_ACCESSIBLE_USER) — root 비밀번호도 사용자도 없으면 400 field=rootPassword")
    void userAccess_enforced() {
        RHELInstallationRequest noAccess = new RHELInstallationRequest(
                1L, 100L, new TimezoneRequest("Asia/Seoul", true), standardPartitions(),
                null, List.of(), 6L, List.of(), true, null);
        assertThatThrownBy(() -> inspector.validateReferences(noAccess))
                .isInstanceOf(com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "rootPassword");
    }

    @Test
    @DisplayName("HF54 — 비밀번호 없는 사용자는 root 비밀번호와 무관하게 400 field=users(옛 CV-6 의 '전부 잠김' 은 이 규칙이 먼저 막는다)")
    void passwordlessUser_rejected() {
        RHELInstallationRequest locked = new RHELInstallationRequest(
                1L, 100L, new TimezoneRequest("Asia/Seoul", true), standardPartitions(),
                null, List.of(new UserRequest("ops", null, null, true, null, false)), 6L, List.of(), true, null);
        assertThatThrownBy(() -> inspector.validateReferences(locked))
                .isInstanceOf(com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException.class)
                .hasFieldOrPropertyWithValue("fieldName", "users")
                .hasMessage("사용자(ops)의 비밀번호를 입력해야 합니다.");
    }

    @Test
    @DisplayName("U13 — 환경 밖이어도 ISO 가 제공하는 사용자 표시 그룹은 통과, 사용자에게 보이지 않는 그룹은 400(설치 프로그램의 선택지와 같은 범위)")
    void userVisibleGroups() {
        // 환경 그룹 {10}, ISO 제공 {10, 30, 40}, 사용자 표시 {30} → 허용 {10, 30}
        stubIso(100L, 5L, List.of(10L), List.of(10L, 30L, 40L), List.of(30L));
        assertThatCode(() -> inspector.validateReferences(rhel(1L, 5L, List.of(10L, 30L)))).doesNotThrowAnyException();
        assertThatThrownBy(() -> inspector.validateReferences(rhel(1L, 5L, List.of(40L))))
                .isInstanceOf(com.example.serverprovision.provisioning.setting.exception.InvalidEnvironmentSelectionException.class);
    }

    @Test
    @DisplayName("U13 추가 수정 — 그 환경에 늘 깔리는 그룹(사용자 표시여도)을 직접 요청하면 400, 고를 수 있는 그룹은 통과")
    void mandatoryGroups_rejected() {
        // 환경 그룹 {10, 20, 30}, 늘 깔림 {10, 20}, 사용자 표시 {20, 30}, ISO 제공 전부 → 허용 {30}
        stubIso(100L, 5L, List.of(10L, 20L, 30L), List.of(10L, 20L, 30L), List.of(20L, 30L), List.of(10L, 20L));
        assertThatCode(() -> inspector.validateReferences(rhel(1L, 5L, List.of(30L)))).doesNotThrowAnyException();
        assertThatThrownBy(() -> inspector.validateReferences(rhel(1L, 5L, List.of(10L))))
                .isInstanceOf(InvalidEnvironmentSelectionException.class);
        assertThatThrownBy(() -> inspector.validateReferences(rhel(1L, 5L, List.of(20L))))
                .isInstanceOf(InvalidEnvironmentSelectionException.class);
    }

    @Test
    @DisplayName("환경이 선택 ISO 의 제공 목록에 없음 → 400 field=environmentId (ISO 스코프)")
    void environmentNotProvidedByIso_throws400() {
        stubIso(100L, 5L, List.of(), List.of()); // ISO 는 env 5 만 제공
        assertThatThrownBy(() -> inspector.validateReferences(rhel(1L, 7L, List.of())))
                .isInstanceOf(InvalidEnvironmentSelectionException.class)
                .hasFieldOrPropertyWithValue("fieldName", "environmentId");
    }

    @Test
    @DisplayName("그룹 = 환경 허용 ∩ ISO 제공 — 교집합 밖 400 · 교집합 안 통과")
    void groupAllowance_isoScoped() {
        // 환경 허용 그룹 {10, 20}, ISO 제공 그룹 {10} → 허용 = {10}.
        stubIso(100L, 6L, List.of(10L, 20L), List.of(10L));

        // 20 은 환경 허용이지만 ISO 미제공 → 400 (ISO 스코프의 핵심 케이스)
        assertThatThrownBy(() -> inspector.validateReferences(rhel(1L, 6L, List.of(10L, 20L))))
                .isInstanceOf(InvalidEnvironmentSelectionException.class)
                .hasFieldOrPropertyWithValue("fieldName", "packageGroupIds");

        assertThatCode(() -> inspector.validateReferences(rhel(1L, 6L, List.of(10L))))
                .doesNotThrowAnyException();
    }
}
