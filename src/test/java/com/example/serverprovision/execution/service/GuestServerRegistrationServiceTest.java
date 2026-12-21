package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.dto.BootIPXEInfoRequest;
import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.execution.vo.MacAddressVO;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.entity.HostNicBinding;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.DiscoveryStage;
import com.example.serverprovision.execution.enums.IpSource;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.execution.repository.HostNicBindingRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.exception.BoardModelInTrashException;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.exception.VendorNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * U1 CP4 — {@link GuestServerRegistrationService} 단위 테스트. 등록 write-set(server/detail/nic/progress) 과
 * 멱등성, 도메인/형식 오류 분기를 검증한다. §D1 : custom 미생성, §D6 : progress seed.
 */
@ExtendWith(MockitoExtension.class)
class GuestServerRegistrationServiceTest {

    @Mock GuestServerRepository guestServerRepository;
    @Mock GuestServerDetailRepository guestServerDetailRepository;
    @Mock HostNicBindingRepository hostNicBindingRepository;
    @Mock ProvisioningProgressRepository provisioningProgressRepository;
    @Mock ProvisioningHistoryRecorder provisioningHistoryRecorder;
    @Mock BoardModelRepository boardModelRepository;
    @Mock BoardAutoRegistrar boardAutoRegistrar;

    GuestServerRegistrationService service() {
        return new GuestServerRegistrationService(
                guestServerRepository, guestServerDetailRepository,
                hostNicBindingRepository, provisioningProgressRepository, provisioningHistoryRecorder, boardModelRepository, boardAutoRegistrar);
    }

    private static final String UUID_STR = "11111111-1111-1111-1111-111111111111";

    private BootIPXEInfoRequest req(String mac, String ip, String uuid, String vendor, String board) {
        return new BootIPXEInfoRequest(mac, ip, uuid, vendor, board);
    }

    private BootIPXEInfoRequest validReq() {
        return req("aa:bb:cc:dd:ee:ff", "10.20.3.11", UUID_STR, "Giga Computing", "MS73-HB1-000");
    }

    @Test
    @DisplayName("등록 성공 — server/detail/nic/progress(seed) 적재, custom 미생성, detail 에 vendor 미저장")
    void register_success_writesFourRows() {
        BoardModel board = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS73-HB1-000").build();
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.empty());
        given(boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(Vendor.GIGABYTE, "MS73-HB1-000"))
                .willReturn(Optional.of(board));
        given(guestServerRepository.save(any(GuestServer.class))).willAnswer(inv -> inv.getArgument(0));

        GuestServer registered = service().initialRegistry(validReq()).server();

        // E1-0b — 게스트 신원 토큰이 등록 트랜잭션에서 발급된다(DEC-5).
        assertThat(registered.getGuestToken()).isNotNull();

        ArgumentCaptor<GuestServerDetail> detailCap = ArgumentCaptor.forClass(GuestServerDetail.class);
        verify(guestServerRepository).save(any(GuestServer.class));
        verify(guestServerDetailRepository).save(detailCap.capture());
        assertThat(detailCap.getValue().getDiscoveryStage()).isEqualTo(DiscoveryStage.IPXE_REGISTERED);
        assertThat(detailCap.getValue().getBoardModel()).isSameAs(board);

        ArgumentCaptor<HostNicBinding> nicCap = ArgumentCaptor.forClass(HostNicBinding.class);
        verify(hostNicBindingRepository).save(nicCap.capture());
        assertThat(nicCap.getValue().isPrimary()).isTrue();
        assertThat(nicCap.getValue().getIpSource()).isEqualTo(IpSource.DHCP);
        assertThat(nicCap.getValue().getMacAddress().value()).isEqualTo("aa:bb:cc:dd:ee:ff");

        ArgumentCaptor<ProvisioningProgress> progCap = ArgumentCaptor.forClass(ProvisioningProgress.class);
        verify(provisioningProgressRepository).save(progCap.capture());
        assertThat(progCap.getValue().getCurrentStep())
                .isEqualTo(com.example.serverprovision.execution.enums.ProvisioningPhaseStep.DIAGNOSTIC_BOOTING);   // ES-2 seed 계약
        assertThat(progCap.getValue().getLastTransitionAt()).isNotNull();

        // E1-0a — U1 유보분 인수: 부트스트래핑 2단계가 SUCCEEDED 단발 2행으로 적재된다.
        verify(provisioningHistoryRecorder).recordInstant(
                any(GuestServer.class), org.mockito.ArgumentMatchers.eq(ProvisioningPhaseStep.NETWORK_ALLOCATING),
                org.mockito.ArgumentMatchers.eq(ProvisioningStatus.SUCCEEDED), any(), any());
        verify(provisioningHistoryRecorder).recordInstant(
                any(GuestServer.class), org.mockito.ArgumentMatchers.eq(ProvisioningPhaseStep.INIT_PERSISTING),
                org.mockito.ArgumentMatchers.eq(ProvisioningStatus.SUCCEEDED), any(), any());
    }

    @Test
    @DisplayName("HF15-3 · 재부팅이 다른 포트(새 MAC)에서 오면 바인딩을 추가한다(primary 아님) — 실기 3호 F-5")
    void reboot_newMac_addsBinding() {
        GuestServer registered = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.of(registered));
        given(hostNicBindingRepository.findByGuestServer_IdAndMacAddress(any(), any())).willReturn(Optional.empty());

        service().initialRegistry(req("30:56:0f:9a:c4:cc", "192.168.1.170", UUID_STR, "Giga Computing", "MS73-HB1-000"));

        org.mockito.ArgumentCaptor<HostNicBinding> captor = org.mockito.ArgumentCaptor.forClass(HostNicBinding.class);
        verify(hostNicBindingRepository).save(captor.capture());
        assertThat(captor.getValue().getMacAddress()).isEqualTo(MacAddressVO.of("30:56:0f:9a:c4:cc"));
        assertThat(captor.getValue().getIpAddress()).isEqualTo(IpAddressVO.of("192.168.1.170"));
        assertThat(captor.getValue().isPrimary()).isFalse();
        verify(guestServerRepository, never()).save(any());
    }

    @Test
    @DisplayName("HF15-3 · 같은 MAC 이 다른 IP 로 오면(재임대) 기존 바인딩의 IP 만 갱신 · 형식 이상은 건너뛴다")
    void reboot_sameMacNewIp_refreshes_malformedSkipped() {
        GuestServer registered = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.of(registered));
        HostNicBinding bound = HostNicBinding.builder().id(UUID.randomUUID()).guestServer(registered)
                .macAddress(MacAddressVO.of("aa:bb:cc:dd:ee:ff")).ipAddress(IpAddressVO.of("10.20.3.11"))
                .ipSource(IpSource.DHCP).isPrimary(true).build();
        given(hostNicBindingRepository.findByGuestServer_IdAndMacAddress(registered.getId(), MacAddressVO.of("aa:bb:cc:dd:ee:ff")))
                .willReturn(Optional.of(bound));

        service().initialRegistry(req("aa:bb:cc:dd:ee:ff", "10.20.3.99", UUID_STR, "Giga Computing", "MS73-HB1-000"));
        assertThat(bound.getIpAddress()).isEqualTo(IpAddressVO.of("10.20.3.99"));
        verify(hostNicBindingRepository, never()).save(any());

        // 형식 이상 MAC — 부팅은 계속되고 바인딩은 손대지 않는다
        service().initialRegistry(req("not-a-mac", "10.20.3.11", UUID_STR, "Giga Computing", "MS73-HB1-000"));
        verify(hostNicBindingRepository, never()).save(any());
    }

    @Test
    @DisplayName("재부팅 멱등성 — 이미 등록된 systemUUID 면 어떤 행도 저장하지 않음 (원장 중복 적재 없음)")
    void register_idempotent_whenAlreadyRegistered() {
        GuestServer registered = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class)))
                .willReturn(Optional.of(registered));
        // 같은 포트 · 같은 IP 로 재부팅 — 바인딩은 있고 바뀐 것이 없다(HF15-3)
        given(hostNicBindingRepository.findByGuestServer_IdAndMacAddress(registered.getId(), MacAddressVO.of("aa:bb:cc:dd:ee:ff")))
                .willReturn(Optional.of(HostNicBinding.builder().id(UUID.randomUUID()).guestServer(registered)
                        .macAddress(MacAddressVO.of("aa:bb:cc:dd:ee:ff")).ipAddress(IpAddressVO.of("10.20.3.11"))
                        .ipSource(IpSource.DHCP).isPrimary(true).build()));

        GuestServer existing = service().initialRegistry(validReq()).server();

        verify(guestServerRepository, never()).save(any());
        verify(guestServerDetailRepository, never()).save(any());
        verify(hostNicBindingRepository, never()).save(any());
        verify(provisioningProgressRepository, never()).save(any());
        verify(provisioningHistoryRecorder, never()).recordInstant(any(), any(), any(), any(), any());
        // HF57 — 토큰 없는 기존 등록분의 발급은 진행 상태를 아는 BootService 가 정한다. 등록 서비스는 토큰을 건드리지 않는다.
        assertThat(existing.getGuestToken()).isNull();
    }

    @Test
    @DisplayName("S23-2-4 — 카탈로그에 없는 모델은 자동 등록 보드로 등록을 이어 가고, 결과에 그 보드를 싣는다")
    void register_unknownBoard_autoRegisters() {
        BoardModel auto = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS73-HB1").build();
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.empty());
        given(boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(eq(Vendor.GIGABYTE), any()))
                .willReturn(Optional.empty());
        given(boardAutoRegistrar.register(Vendor.GIGABYTE, "MS73-HB1-000", "MS73-HB1")).willReturn(auto);
        given(guestServerRepository.save(any(GuestServer.class))).willAnswer(inv -> inv.getArgument(0));

        GuestRegistration result = service().initialRegistry(validReq());

        assertThat(result.autoRegistered()).containsSame(auto);
        ArgumentCaptor<GuestServerDetail> detailCap = ArgumentCaptor.forClass(GuestServerDetail.class);
        verify(guestServerDetailRepository).save(detailCap.capture());
        assertThat(detailCap.getValue().getBoardModel()).isSameAs(auto);
    }

    @Test
    @DisplayName("S23-2-4 — 자동 등록이 휴지통 동명으로 거절되면 서버를 저장하지 않는다")
    void register_unknownBoardInTrash_savesNothing() {
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.empty());
        given(boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(eq(Vendor.GIGABYTE), any()))
                .willReturn(Optional.empty());
        given(boardAutoRegistrar.register(Vendor.GIGABYTE, "MS73-HB1-000", "MS73-HB1"))
                .willThrow(new BoardModelInTrashException(Vendor.GIGABYTE, "MS73-HB1"));

        assertThatThrownBy(() -> service().initialRegistry(validReq()))
                .isInstanceOf(BoardModelInTrashException.class);
        verify(guestServerRepository, never()).save(any());
    }

    @Test
    @DisplayName("이미 카탈로그에 있는 모델이면 자동 등록하지 않고 결과에 자동 등록 보드가 없다")
    void register_knownBoard_noAutoRegistration() {
        BoardModel board = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS73-HB1-000").build();
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.empty());
        given(boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(Vendor.GIGABYTE, "MS73-HB1-000"))
                .willReturn(Optional.of(board));
        given(guestServerRepository.save(any(GuestServer.class))).willAnswer(inv -> inv.getArgument(0));

        GuestRegistration result = service().initialRegistry(validReq());

        assertThat(result.autoRegistered()).isEmpty();
        verify(boardAutoRegistrar, never()).register(any(), any(), any());
    }

    @Test
    @DisplayName("알 수 없는 vendor(ipxeName) → VendorNotFoundException")
    void register_unknownVendor_throws() {
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.empty());

        assertThatThrownBy(() -> service().initialRegistry(
                req("aa:bb:cc:dd:ee:ff", "10.20.3.11", UUID_STR, "NoSuchVendor", "MS73-HB1-000")))
                .isInstanceOf(VendorNotFoundException.class);
    }

    @Test
    @DisplayName("systemUUID 공백 → IllegalArgumentException (advice 400 매핑 대상)")
    void register_blankUuid_throws() {
        assertThatThrownBy(() -> service().initialRegistry(
                req("aa:bb:cc:dd:ee:ff", "10.20.3.11", "   ", "Giga Computing", "MS73-HB1-000")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("systemUUID 형식 오류 → IllegalArgumentException (advice 400 매핑 대상)")
    void register_malformedUuid_throws() {
        assertThatThrownBy(() -> service().initialRegistry(
                req("aa:bb:cc:dd:ee:ff", "10.20.3.11", "not-a-uuid", "Giga Computing", "MS73-HB1-000")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ==== 보드 모델 결정 — Gigabyte -000 접미사 정규화 (D12) =====================

    @Test
    @DisplayName("Gigabyte -000 — 원본 miss 시 정규화(MS03-CE0)로 exact 매칭 성공")
    void register_resolvesGigabyteSuffix() {
        BoardModel board = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS03-CE0").build();
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.empty());
        given(boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(Vendor.GIGABYTE, "MS03-CE0-000"))
                .willReturn(Optional.empty());                          // 원본 miss
        given(boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(Vendor.GIGABYTE, "MS03-CE0"))
                .willReturn(Optional.of(board));                        // 정규화 hit
        given(guestServerRepository.save(any(GuestServer.class))).willAnswer(inv -> inv.getArgument(0));

        service().initialRegistry(req("aa:bb:cc:dd:ee:ff", "10.20.3.11", UUID_STR, "Giga Computing", "MS03-CE0-000"));

        ArgumentCaptor<GuestServerDetail> detailCap = ArgumentCaptor.forClass(GuestServerDetail.class);
        verify(guestServerDetailRepository).save(detailCap.capture());
        assertThat(detailCap.getValue().getBoardModel()).isSameAs(board);
    }

    @Test
    @DisplayName("원본 exact 우선 — 카탈로그가 보고값과 동일하면 정규화 쿼리 미시도(과잉 제거 방지)")
    void register_rawExactWins_noCanonicalQuery() {
        BoardModel board = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS03-CE0-000").build();
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.empty());
        given(boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(Vendor.GIGABYTE, "MS03-CE0-000"))
                .willReturn(Optional.of(board));                        // 원본 hit
        given(guestServerRepository.save(any(GuestServer.class))).willAnswer(inv -> inv.getArgument(0));

        service().initialRegistry(req("aa:bb:cc:dd:ee:ff", "10.20.3.11", UUID_STR, "Giga Computing", "MS03-CE0-000"));

        verify(boardModelRepository, never())
                .findByVendorAndModelNameAndIsDeletedFalse(Vendor.GIGABYTE, "MS03-CE0");
    }

    @Test
    @DisplayName("목록에 없는 제조사(S23-2-3 에서 뺀 Asus) — VendorNotFoundException, 보드 조회까지 가지 않음")
    void register_removedVendor_rejected() {
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class))).willReturn(Optional.empty());

        assertThatThrownBy(() -> service().initialRegistry(
                req("aa:bb:cc:dd:ee:ff", "10.20.3.11", UUID_STR, "Asus", "P13R-E-000")))
                .isInstanceOf(com.example.serverprovision.management.board.exception.VendorNotFoundException.class);
        verify(boardModelRepository, never()).findByVendorAndModelNameAndIsDeletedFalse(any(), any());
    }

    @Test
    @DisplayName("회수 후 재시도(U6 D-3) — 회수 이력만 있는 systemUUID 는 신규 등록으로 흐른다")
    void register_retryAfterDecommission_registersNew() {
        BoardModel board = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS73-HB1-000").build();
        given(guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(any(UUID.class)))
                .willReturn(Optional.empty());                         // 활성 없음 — 멱등 바인딩 제외
        given(guestServerRepository.existsBySystemUUID(any(UUID.class))).willReturn(true);   // 회수 이력 존재
        given(boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(Vendor.GIGABYTE, "MS73-HB1-000"))
                .willReturn(Optional.of(board));
        given(guestServerRepository.save(any(GuestServer.class))).willAnswer(inv -> inv.getArgument(0));

        GuestServer registered = service().initialRegistry(validReq()).server();

        assertThat(registered.getGuestToken()).isNotNull();
        verify(guestServerRepository).save(any(GuestServer.class));   // 회수 행 재사용이 아니라 새 행
    }
}
