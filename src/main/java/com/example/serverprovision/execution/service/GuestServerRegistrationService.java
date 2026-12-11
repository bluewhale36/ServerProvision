package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.dto.BootIPXEInfoRequest;
import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.entity.GuestServer;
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
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.execution.vo.MacAddressVO;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.id.uuid.UuidVersion7Strategy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * iPXE 최초 부팅 등록. 한 요청으로 정체성(guest_server) + 인벤토리(guest_server_detail) +
 * 호스트 NIC(host_nic_binding) + 진행 상태 seed(provisioning_progress) 를 함께 적재한다.
 *
 * <p>U1 §D1 : 옛 빈 {@code guest_server_custom} 생성을 제거(테이블 폐지). §D6 : progress seed 행을 만들어
 * 1:1 불변을 유지하고 상세 UI 에 단계를 노출한다. §D2 : detail 에 vendor 를 저장하지 않는다(boardModel 도출).
 * §D10 : 형식 오류(systemUUID/MAC/IP)는 {@link IllegalArgumentException} 으로 advice 가 400 으로 매핑한다.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GuestServerRegistrationService {

    private final GuestServerRepository guestServerRepository;
    private final GuestServerDetailRepository guestServerDetailRepository;
    private final HostNicBindingRepository hostNicBindingRepository;
    private final ProvisioningProgressRepository provisioningProgressRepository;
    private final ProvisioningHistoryRecorder provisioningHistoryRecorder;

    private final BoardModelRepository boardModelRepository;
    private final BoardAutoRegistrar boardAutoRegistrar;

    @Transactional
    public GuestRegistration initialRegistry(BootIPXEInfoRequest req) {
        // 형식 검증 — null/blank 면 UUID.fromString 이 NPE 를 내므로 사전 가드. 형식 오류는 IllegalArgumentException → 400.
        String systemUuidStr = req.systemUUID();
        if (systemUuidStr == null || systemUuidStr.isBlank()) {
            throw new IllegalArgumentException("systemUUID 가 비어 있습니다.");
        }
        UUID systemUUID = UUID.fromString(systemUuidStr.trim());

        // 재부팅 멱등성 — PXE 클라이언트는 매 부팅마다 /boot 를 호출하므로 중복 등록을 사전 차단한다.
        // 기존 등록분은 토큰만 lazy 발급(E1-0b — U1 시절 행 보정)하고 그대로 반환해 dispatch 입력이 된다.
        // 멱등 바인딩은 활성 행 한정(U6 D-3) — 회수 행만 남은 UUID 의 새 부팅은 "회수 후 재시도" 로
        // 신규 등록을 타고, R13(등록 즉시 진단 자동)이 곧바로 무인 수집을 돌린다.
        var existing = guestServerRepository.findBySystemUUIDAndDecommissionedAtIsNull(systemUUID);
        if (existing.isPresent()) {
            existing.get().issueTokenIfAbsent();
            bindBootNic(existing.get(), req);   // HF15-3 — 다른 포트 · 재임대 IP 를 바인딩에 반영
            log.info("이미 등록된 서버 재부팅 — 등록 생략 : systemUUID={}", systemUUID);
            return GuestRegistration.of(existing.get());
        }
        if (guestServerRepository.existsBySystemUUID(systemUUID)) {
            log.info("회수 후 재시도 — 회수 이력이 있는 systemUUID 의 새 부팅, 신규 등록으로 진행 : systemUUID={}",
                    systemUUID);
        }

        Vendor vendor = Vendor.findByIpxeName(req.vendor());
        ResolvedBoard resolved = resolveBoardModel(vendor, req.boardModel());
        BoardModel boardModel = resolved.board();

        GuestServer server = guestServerRepository.save(
                GuestServer.builder()
                        .id(newId())
                        .systemUUID(systemUUID)
                        .build()
        );
        server.issueTokenIfAbsent();   // 게스트 신원 토큰 발급(DEC-5) — 부팅 응답 커널 인자로 전달된다.

        guestServerDetailRepository.save(
                GuestServerDetail.builder()
                        .id(newId())
                        .guestServer(server)
                        .boardModel(boardModel)
                        .discoveryStage(DiscoveryStage.IPXE_REGISTERED)
                        .build()
        );

        LocalDateTime now = LocalDateTime.now();
        hostNicBindingRepository.save(
                HostNicBinding.builder()
                        .id(newId())
                        .guestServer(server)
                        .macAddress(MacAddressVO.of(req.macAddress()))
                        .ipAddress(IpAddressVO.of(req.ipAddress()))
                        .ipSource(IpSource.DHCP)   // iPXE 단계의 IP 는 DHCP 할당분.
                        .isPrimary(true)           // 최초 등록 NIC = LAN1 = primary.
                        .build()                   // 바인딩 시각 = BaseTimeEntity.createdAt 흡수(별도 bounded_at 제거)
        );

        // 진행 상태 seed — 1:1 불변 유지 + 상세 UI 단계 노출(§D6). 커서 = 다음 목표 step(ES-2 D-1):
        // 부트스트래핑 instant 2행은 이 등록 트랜잭션에서 즉시 종결되므로 커서가 거기 머물 이유가 없고,
        // 다음 목표인 진단 진입 step 을 가리킨다. motion 은 미개시라 NULL(실행 창 밖, D4 불변식).
        provisioningProgressRepository.save(
                ProvisioningProgress.builder()
                        .id(newId())
                        .guestServer(server)
                        .currentStep(ProvisioningPhaseStep.DIAGNOSTIC_BOOTING)
                        .lastTransitionAt(now)
                        .build()
        );

        // U1 유보분 인수(E1-0a) — 부트스트래핑 2단계의 수행 실체가 곧 이 등록 트랜잭션이므로 완료 사실을
        // 단발 적재한다. 위 멱등 가드가 재부팅 재진입을 걸러 중복 행이 생기지 않는다.
        provisioningHistoryRecorder.recordInstant(server, ProvisioningPhaseStep.NETWORK_ALLOCATING,
                ProvisioningStatus.SUCCEEDED, null, now);
        provisioningHistoryRecorder.recordInstant(server, ProvisioningPhaseStep.INIT_PERSISTING,
                ProvisioningStatus.SUCCEEDED, null, now);

        log.info("신규 서버 등록 완료 : systemUUID={}, vendor={}, boardModel={}, mac={}",
                systemUUID, vendor, boardModel.getModelName(), req.macAddress());
        return new GuestRegistration(server, resolved.autoRegistered() ? boardModel : null);
    }

    /**
     * 재부팅이 보고한 NIC 을 바인딩에 반영한다(HF15-3 · 실기 3호 F-5). 등록 때와 다른 포트에 꽂혀 부팅하면 새 MAC 의 바인딩을
     * 추가하고(primary 는 최초 등록 NIC 그대로), 같은 포트가 다른 IP 를 받았으면 IP 를 갱신한다. 매칭은 systemUUID 로 이미
     * 끝났으므로 형식이 어긋난 MAC · IP 는 부팅을 막지 않고 건너뛴다(관용).
     */
    private void bindBootNic(GuestServer server, BootIPXEInfoRequest req) {
        MacAddressVO mac;
        IpAddressVO ip;
        try {
            mac = MacAddressVO.of(req.macAddress());
            ip = req.ipAddress() == null || req.ipAddress().isBlank() ? null : IpAddressVO.of(req.ipAddress());
        } catch (IllegalArgumentException malformed) {
            log.warn("재부팅 NIC 형식 이상 — 바인딩 갱신 생략 : guestServerId={}, mac={}, ip={}",
                    server.getId(), req.macAddress(), req.ipAddress());
            return;
        }
        Optional<HostNicBinding> bound = hostNicBindingRepository.findByGuestServer_IdAndMacAddress(server.getId(), mac);
        if (bound.isPresent()) {
            if (bound.get().refreshIp(ip)) {
                log.info("호스트 NIC IP 갱신(재임대) : guestServerId={}, mac={}, ip={}", server.getId(), mac.value(), ip.value());
            }
            return;
        }
        hostNicBindingRepository.save(
                HostNicBinding.builder()
                        .id(newId())
                        .guestServer(server)
                        .macAddress(mac)
                        .ipAddress(ip)
                        .ipSource(IpSource.DHCP)
                        .isPrimary(false)   // 최초 등록 NIC 이 primary — 이 포트는 부팅에 쓰인 추가 NIC
                        .build());
        log.info("호스트 NIC 바인딩 추가(다른 포트로 부팅) : guestServerId={}, mac={}, ip={}",
                server.getId(), mac.value(), ip == null ? null : ip.value());
    }

    private record ResolvedBoard(BoardModel board, boolean autoRegistered) {
    }

    /**
     * iPXE 가 보고한 (vendor, product) 로 카탈로그 보드 모델을 결정한다. 항상 exact 매칭이라 결과는 0 또는 1 건이다.
     * 보고 원본, 제조사 규약으로 정규화한 값({@link Vendor#canonicalizeReportedModel}) 순서로 찾고,
     * 둘 다 없으면 {@link BoardAutoRegistrar} 가 미검증 보드로 만든다(S23-2-4).
     */
    private ResolvedBoard resolveBoardModel(Vendor vendor, String reportedModel) {
        String canonical = vendor.canonicalizeReportedModel(reportedModel);
        return boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(vendor, reportedModel)
                .or(() -> findCanonical(vendor, reportedModel, canonical))
                .map(found -> new ResolvedBoard(found, false))
                .orElseGet(() -> new ResolvedBoard(boardAutoRegistrar.register(vendor, reportedModel, canonical), true));
    }

    private Optional<BoardModel> findCanonical(Vendor vendor, String reportedModel, String canonical) {
        if (canonical == null || canonical.equals(reportedModel)) {
            return Optional.empty();
        }
        Optional<BoardModel> match = boardModelRepository.findByVendorAndModelNameAndIsDeletedFalse(vendor, canonical);
        match.ifPresent(board -> log.info("보드 모델 정규화 매칭 : reported={}, canonical={}, vendor={}",
                reportedModel, canonical, vendor));
        return match;
    }

    // 시간 정렬 가능한 UUID v7 — PK 클러스터링 이점. generateUuid 의 session 인자는 미사용이라 null 안전.
    private static UUID newId() {
        return UuidVersion7Strategy.INSTANCE.generateUuid(null);
    }
}
