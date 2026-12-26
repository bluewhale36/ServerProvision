package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.collection.service.BiosCollectionGuard;
import com.example.serverprovision.execution.engine.osinstall.OsFamilyInstaller;
import com.example.serverprovision.execution.engine.osinstall.OsFamilyNameProvider;
import com.example.serverprovision.execution.engine.osinstall.OsInstallLedger;
import com.example.serverprovision.execution.engine.osinstall.OsInstallTimeoutPolicy;
import com.example.serverprovision.execution.engine.osinstall.OsInstallingExecutor;
import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.dto.request.ServerListQuery;
import com.example.serverprovision.execution.repository.GuestServerSpecifications;
import com.example.serverprovision.execution.vo.ServerScope;
import com.example.serverprovision.global.web.list.Paging;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import com.example.serverprovision.execution.engine.raid.RaidConfigurationResolutionProvider;
import com.example.serverprovision.execution.engine.raid.RaidExistingConfigPolicy;
import com.example.serverprovision.execution.engine.raid.RaidInventory;
import com.example.serverprovision.execution.engine.raid.RaidPlan;
import com.example.serverprovision.execution.engine.raid.RaidPlanOutcome;
import com.example.serverprovision.execution.engine.raid.RaidPlanRejection;
import java.util.Optional;

import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.dto.response.OsSettingOutcomeResponse;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingLedger;
import com.example.serverprovision.execution.dto.response.GuestServerListResponse;
import com.example.serverprovision.execution.dto.response.GuestServerSummaryResponse;
import com.example.serverprovision.execution.engine.firmware.FlashEvent;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import com.example.serverprovision.execution.engine.firmware.FlashWaitKind;
import com.example.serverprovision.execution.engine.firmware.BmcContact;
import com.example.serverprovision.execution.engine.firmware.BmcContactStatus;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProviders;
import com.example.serverprovision.execution.engine.firmware.AxisFlashState;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.phase.HoldTtlPolicy;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolutionProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.entity.HostNicBinding;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.GuestSilence;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.vo.RegistrationAge;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.execution.repository.HostNicBindingRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.execution.vo.HardwareSpec;
import com.example.serverprovision.execution.vo.SpecGroupKey;
import com.example.serverprovision.execution.vo.SoftwareSpec;
import com.example.serverprovision.execution.engine.WorkerObservations;
import com.example.serverprovision.execution.engine.firmware.step.FlashContext;
import com.example.serverprovision.execution.engine.setting.SettingAxis;
import com.example.serverprovision.execution.engine.setting.SettingLedger;
import com.example.serverprovision.execution.engine.setting.BmcSettingItem;
import com.example.serverprovision.global.util.RemainingTimeText;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 게스트 서버 조회 전용 application service (U1 §D11: execution 이 애그리거트 소유).
 * vendor·운영상태는 엔티티 그래프(boardModel·progress)에서 도출해 Response 에 싣는다 — 추가 조회·저장 0.
 */
@Service
@RequiredArgsConstructor
public class GuestServerQueryService {

    private final GuestServerRepository guestServerRepository;
    private final RaidConfigurationResolutionProvider raidConfigurationResolutionProvider;
    private final com.example.serverprovision.execution.repository.RaidVolumeRepository raidVolumeRepository;
    private final GuestServerDetailRepository detailRepository;
    private final HostNicBindingRepository nicRepository;
    private final ProvisioningProgressRepository progressRepository;
    private final ProvisioningHistoryRepository provisioningHistoryRepository;
    private final FirmwareResolutionProvider firmwareResolutionProvider;   // E2-1-b — 조회 시 해석 1회
    private final HoldTtlPolicy holdTtlPolicy;
    private final RetryPolicy retryPolicy;   // 재시도 가능 판정 — 화면 · 가드 공용 SSOT
    private final FlashTimeoutPolicy flashTimeoutPolicy;   // E2-2 — 화면의 잔여 시한과 워커가 같은 값을 본다
    private final SettingLedger settingLedger;             // E2-4 — 설정 원장 meta 판독(작성과 같은 SSOT)
    private final WorkerObservations workerObservations;
    private final ObjectMapper objectMapper;
    private final OsInstallingExecutor osInstallingExecutor;                         // E4-1-b-4-2 — 카드 계열 · 준비도(게이트와 같은 판정)
    private final OsFamilyNameProvider osFamilyNames;                                // E4-1-b-4-2 — 정의서 OS 계열 화면 이름
    private final OsInstallCardAssemblers osInstallCardAssemblers;                   // E4-1-b-4-2 — 카드의 계열 내용(계열마다 조립기 하나)
    private final OsSettingLedger osSettingLedger;                                   // E4-1-b-7 — OS 설정 패널(첫 부팅 판정)
    private final Clock clock;   // HF13 — 이 클래스의 모든 "지금" 은 이 시계 하나(그룹 눈금 · 잔여 분 · 접촉 판정)
    private final com.example.serverprovision.execution.engine.firmware.FlashProgressBoard flashProgressBoard;   // 굽기 진행률(2026-09-17)
    private final com.example.serverprovision.execution.engine.WorkerStallBoard workerStallBoard;
    private final com.example.serverprovision.execution.engine.firmware.BmcContactBoard bmcContactBoard;
    private final FirmwareUpdateProviders firmwareUpdateProviders;   // 굽기 워커와 같은 판정으로 굽기 수단의 유무를 본다
    private final BiosCollectionGuard biosCollectionGuard;

    private static final DateTimeFormatter OBSERVATION_TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    /** "접촉 중" 판정 임계 — 게스트 폴링 주기(30초) 3회 이내(E1-2, DEC-32 표시 규칙). */
    private static final long CONTACT_ACTIVE_SECONDS = 90;

    /** 결손 대기 중인 서버의 굽기 구간 문구. 남은 시간이 쉼표로 이어 붙으므로 마침표 없는 구로 둔다. 사유는 경고판이 보인다. */
    private static final String RESOURCE_WAITING = "자원이 갖춰지기를 기다리는 중";
    /** 착수 전 신원 확인의 구간 문구. 남은 시간이 쉼표로 이어 붙으므로 마침표 없는 구로 둔다. */
    private static final String IDENTITY_CHECKING = "BMC 신원을 확인하는 중";
    /** 착수한 뒤의 신원 확인이 닿지 못하는 동안의 구간 문구. 다음 일의 예고 대신 지금 막힌 일을 말한다. */
    private static final String IDENTITY_RECHECKING = "BMC 신원을 다시 확인하는 중";

    /** 구울 것을 다 마쳤거나 남은 것이 모두 건너뛸 것일 때의 굽기 구간 문구. 다음 일이 전원 투입이다. */
    private static final String POWER_ON_SOON = "전원을 곧 켭니다";

    @Transactional(readOnly = true)
    public List<GuestServerSummaryResponse> findAll() {
        // 회수 행 포함 전체 — 그룹 구성 갈림 판정처럼 회수 멤버의 스펙 키도 필요한 소비처가 쓴다(U6 D-4).
        return assembleSummaries(guestServerRepository.findAllByOrderByCreatedAtDesc());
    }

    /**
     * 지정한 서버들의 요약 (U3-4) — 그룹 화면이 멤버와 후보를 그릴 때 쓴다.
     *
     * <p>전체를 읽어 걸러내지 않고 대상만 읽는 이유는, 그룹이 다루는 것이 전체가 아니라 <b>고른 몇 대</b>이기
     * 때문이다. 정렬은 목록과 같은 최신순으로 맞춰 두 화면의 서버 순서가 어긋나지 않게 한다.</p>
     */
    @Transactional(readOnly = true)
    public List<GuestServerSummaryResponse> findSummaries(Collection<UUID> serverIds) {
        if (serverIds == null || serverIds.isEmpty()) {
            return List.of();
        }
        return assembleSummaries(guestServerRepository.findAllById(serverIds).stream()
                .sorted(Comparator.comparing(GuestServer::getCreatedAt).reversed())
                .toList());
    }

    /** 서버 목록 → 요약 목록. 연관(상세 · NIC · 진행)을 id 묶음으로 한 번씩만 읽어 N+1 을 피한다. */
    private List<GuestServerSummaryResponse> assembleSummaries(List<GuestServer> servers) {
        if (servers.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = servers.stream().map(GuestServer::getId).toList();

        Map<UUID, GuestServerDetail> detailByServer = detailRepository.findAllByServerIdInWithBoardModel(ids).stream()
                .collect(Collectors.toMap(d -> d.getGuestServer().getId(), Function.identity(), (a, b) -> a));
        Map<UUID, HostNicBinding> primaryNicByServer = nicRepository.findPrimaryByServerIdIn(ids).stream()
                .collect(Collectors.toMap(n -> n.getGuestServer().getId(), Function.identity(), (a, b) -> a));
        Map<UUID, ProvisioningProgress> progressByServer = progressRepository.findAllByGuestServer_IdIn(ids).stream()
                .collect(Collectors.toMap(p -> p.getGuestServer().getId(), Function.identity(), (a, b) -> a));

        return servers.stream()
                .map(s -> toSummary(
                        s,
                        detailByServer.get(s.getId()),
                        primaryNicByServer.get(s.getId()),
                        progressByServer.get(s.getId())))
                .toList();
    }

    /**
     * 목록 화면용 그룹 조립 (U3-3 · S8-2 개정) — 등록 진행 중을 먼저 가르고, 스펙 보유 서버만 시간 구간 × 스펙으로 묶는다.
     *
     * <p>그룹 키는 JSON 컬럼 안의 값으로 만들어지므로 SQL 로 묶을 수 없다. 대신 검색 · 필터는 S8-2 부터 SQL
     * ({@link GuestServerSpecifications})이 먼저 걸러, 묶음은 조건에 맞는 서버만 대상으로 한다 — 표 보기와 같은 술어다.
     * 회수 제외도 그 술어의 한 축이다(U6 D-4).</p>
     */
    @Transactional(readOnly = true)
    public GuestServerListResponse findGrouped(ServerListQuery query, ServerScope scope) {
        return assembleGroups(guestServerRepository.findAll(
                GuestServerSpecifications.of(query, scope), Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    /**
     * 표 보기 한 쪽(S8-2) — 같은 술어로 거르고 화이트리스트 정렬로 한 쪽만 읽은 뒤, 그 쪽의 서버만 요약한다
     * (상세 · NIC · 진행을 id 묶음으로 한 번씩 — N+1 없음).
     */
    @Transactional(readOnly = true)
    public Page<GuestServerSummaryResponse> findPage(ServerListQuery query, ServerScope scope, Pageable pageable) {
        Page<GuestServer> page = guestServerRepository.findAll(
                GuestServerSpecifications.of(query, scope), Paging.of(pageable, query.sort(), query.dir()));
        return new PageImpl<>(assembleSummaries(page.getContent()), page.getPageable(), page.getTotalElements());
    }

    /** 활성 서버 요약(U6 D-4) — 그룹 '서버 넣기' 후보처럼 회수 서버가 나오면 안 되는 소비처가 쓴다. */
    @Transactional(readOnly = true)
    public List<GuestServerSummaryResponse> findActive() {
        return assembleSummaries(guestServerRepository.findAllByDecommissionedAtIsNullOrderByCreatedAtDesc());
    }

    /**
     * 지정한 서버들만 같은 방식으로 묶는다 (U3-4 개정) — 그룹 상세의 '서버 넣기' 고르기 화면이 쓴다.
     *
     * <p>고르는 화면이 목록 화면과 <b>다른 방식으로</b> 서버를 늘어놓으면, 운영자는 방금 본 묶음을
     * 고르는 자리에서 다시 찾아야 한다. 같은 조립을 그대로 쓰면 그 대조가 필요 없다.</p>
     */
    @Transactional(readOnly = true)
    public GuestServerListResponse findGroupedFor(Collection<UUID> serverIds) {
        if (serverIds == null || serverIds.isEmpty()) {
            return new GuestServerListResponse(null, List.of());
        }
        return assembleGroups(guestServerRepository.findAllById(serverIds).stream()
                .sorted(Comparator.comparing(GuestServer::getCreatedAt).reversed())
                .toList());
    }

    /** 서버 목록 → 시간 × 스펙 그룹 응답. 연관은 id 묶음으로 한 번씩만 읽는다. */
    private GuestServerListResponse assembleGroups(List<GuestServer> servers) {
        if (servers.isEmpty()) {
            return new GuestServerListResponse(null, List.of());
        }
        List<UUID> ids = servers.stream().map(GuestServer::getId).toList();

        Map<UUID, GuestServerDetail> detailByServer = detailRepository.findAllByServerIdInWithBoardModel(ids).stream()
                .collect(Collectors.toMap(d -> d.getGuestServer().getId(), Function.identity(), (a, b) -> a));
        Map<UUID, HostNicBinding> primaryNicByServer = nicRepository.findPrimaryByServerIdIn(ids).stream()
                .collect(Collectors.toMap(n -> n.getGuestServer().getId(), Function.identity(), (a, b) -> a));
        Map<UUID, ProvisioningProgress> progressByServer = progressRepository.findAllByGuestServer_IdIn(ids).stream()
                .collect(Collectors.toMap(p -> p.getGuestServer().getId(), Function.identity(), (a, b) -> a));

        LocalDateTime now = LocalDateTime.now(clock);
        List<GuestServer> visible = servers;   // S8-2 — 단계 필터는 SQL 술어가 이미 걸렀다

        // 스펙 보유 여부로 두 갈래 — 그룹 키를 만들 재료가 있는가가 곧 자격이다(DEC-B)
        List<GuestServer> grouped = new ArrayList<>();
        List<GuestServer> pending = new ArrayList<>();
        for (GuestServer s : visible) {
            GuestServerDetail detail = detailByServer.get(s.getId());
            if (detail != null && detail.isDiagnosticEnriched()) {
                grouped.add(s);
            } else {
                pending.add(s);
            }
        }

        Function<GuestServer, GuestServerSummaryResponse> toRow = s -> toSummary(
                s, detailByServer.get(s.getId()), primaryNicByServer.get(s.getId()), progressByServer.get(s.getId()));

        return new GuestServerListResponse(
                buildPending(pending, progressByServer, toRow),
                buildTimeGroups(grouped, now, toRow));
    }

    /**
     * '등록 진행 중' 조립 — 0대면 {@code null} 을 돌려 뷰가 블록 자체를 그리지 않게 한다.
     * 둘로 가르는 기준은 진단 phase 도달 여부다(부팅 · 네트워크 점검 대상 / 기다리면 되는 대상).
     */
    private GuestServerListResponse.PendingRegistrations buildPending(
            List<GuestServer> pending,
            Map<UUID, ProvisioningProgress> progressByServer,
            Function<GuestServer, GuestServerSummaryResponse> toRow) {

        if (pending.isEmpty()) {
            return null;
        }
        List<GuestServerSummaryResponse> registeredOnly = new ArrayList<>();
        List<GuestServerSummaryResponse> collecting = new ArrayList<>();
        for (GuestServer s : pending) {
            ProvisioningProgress progress = progressByServer.get(s.getId());
            boolean reachedDiagnose = progress != null
                    && progress.currentPhase().ordinal() >= ProvisioningPhase.DIAGNOSE_LINUX.ordinal();
            (reachedDiagnose ? collecting : registeredOnly).add(toRow.apply(s));
        }
        return new GuestServerListResponse.PendingRegistrations(
                List.copyOf(registeredOnly), List.copyOf(collecting));
    }

    /**
     * 시간 구간 × 스펙 그룹 조립 — 멤버가 없는 구간과 그룹은 원소로 만들지 않는다.
     *
     * <p>행(요약)을 먼저 만들고 그 행이 들고 있는 키로 묶는다(U3-4). 예전에는 엔티티를 묶은 뒤 행으로 옮겨
     * 하드웨어 JSON 을 키 한 번 · 라벨 한 번 두 차례 파싱했는데, 키를 요약에 실으면서 한 번으로 줄었다.</p>
     */
    private List<GuestServerListResponse.TimeGroup> buildTimeGroups(
            List<GuestServer> grouped,
            LocalDateTime now,
            Function<GuestServer, GuestServerSummaryResponse> toRow) {

        // 눈금이 동적이라 미리 정해진 상수 목록이 없다 — 실제로 등장한 묶음만 모아 최근순으로 세운다.
        // 그래서 "빈 구간을 건너뛴다" 가 별도 분기 없이 성립한다(애초에 키가 만들어지지 않는다).
        Map<RegistrationAge, List<GuestServerSummaryResponse>> byBucket = new TreeMap<>();
        for (GuestServer s : grouped) {
            byBucket.computeIfAbsent(RegistrationAge.of(s.getCreatedAt(), now), b -> new ArrayList<>())
                    .add(toRow.apply(s));
        }

        List<GuestServerListResponse.TimeGroup> timeGroups = new ArrayList<>();
        for (Map.Entry<RegistrationAge, List<GuestServerSummaryResponse>> bucketEntry : byBucket.entrySet()) {
            Map<SpecGroupKey, List<GuestServerSummaryResponse>> bySpec = new LinkedHashMap<>();
            for (GuestServerSummaryResponse row : bucketEntry.getValue()) {
                bySpec.computeIfAbsent(row.specGroupKey(), k -> new ArrayList<>()).add(row);
            }
            List<GuestServerListResponse.SpecGroup> specGroups = bySpec.entrySet().stream()
                    .map(e -> new GuestServerListResponse.SpecGroup(
                            e.getKey(), e.getValue().getFirst().specLabel(), e.getValue()))
                    .toList();
            timeGroups.add(new GuestServerListResponse.TimeGroup(bucketEntry.getKey(), specGroups));
        }
        return List.copyOf(timeGroups);
    }

    /** 사람이 읽는 그룹 요약 — 동치 판정은 {@link SpecGroupKey} 가 하고 이 문자열은 표시 전용이다. */
    private String specLabelOf(String boardModelName, HardwareSpec spec) {
        List<String> parts = new ArrayList<>();
        parts.add(boardModelName);
        if (spec != null && spec.cpuSockets() != null && !spec.cpuSockets().isEmpty()) {
            String model = spec.cpuSockets().getFirst().model();
            parts.add((model == null ? "CPU" : model) + " ×" + spec.cpuSockets().size());
        }
        if (spec != null && spec.memoryModules() != null && !spec.memoryModules().isEmpty()) {
            String size = spec.memoryModules().getFirst().size();
            parts.add((size == null ? "메모리" : size) + " ×" + spec.memoryModules().size());
        }
        if (spec != null && spec.disks() != null && !spec.disks().isEmpty()) {
            parts.add("디스크 " + spec.disks().size() + "개");
        }
        if (spec != null && spec.pcieDevices() != null && !spec.pcieDevices().isEmpty()) {
            // 키(SpecGroupKey)가 온보드를 빼고 세므로 라벨도 같은 대상을 센다 — 라벨이 같은데 묶음이 갈리면 운영자가 이유를 못 본다(HF15-6 CP5 O-1)
            long addIn = spec.pcieDevices().stream()
                    .filter(p -> p == null || p.mount() != com.example.serverprovision.execution.enums.PcieMount.ONBOARD)
                    .count();
            parts.add(addIn > 0 ? "PCIe " + addIn + "장" : "추가 PCIe 미장착");
        }
        return String.join(", ", parts);
    }

    @Transactional(readOnly = true)
    public GuestServerDetailResponse findDetail(UUID id) {
        GuestServer server = guestServerRepository.findById(id)
                .orElseThrow(() -> new GuestServerNotFoundException(id));

        GuestServerDetail detail = detailRepository.findByServerIdWithBoardModel(id).orElse(null);
        List<HostNicBinding> nics = nicRepository.findAllByServerIdOrderByPrimary(id);
        ProvisioningProgress progress = progressRepository.findByGuestServer_Id(id).orElse(null);
        List<ProvisioningHistory> steps = provisioningHistoryRepository.findAllByServerIdOrderByStartedAt(id);

        return toDetail(server, detail, nics, progress, steps);
    }

    // ─────────────────────────── 매핑 (vendor / status 도출) ───────────────────────────

    private GuestServerSummaryResponse toSummary(
            GuestServer server, GuestServerDetail detail, HostNicBinding primaryNic, ProvisioningProgress progress) {
        // 스펙은 수집이 끝난 서버만 갖는다. 그 전에는 키를 만들 재료가 없으므로 둘 다 null 로 둔다
        // (SpecGroupKey.of 는 재료가 있다는 전제로 부른다). 파싱은 여기 한 번뿐이다.
        boolean specAvailable = detail != null && detail.isDiagnosticEnriched();
        HardwareSpec spec = specAvailable ? parseTolerant(detail.getHardwareSpec(), HardwareSpec.class) : null;
        String boardModelName = detail != null ? detail.getBoardModel().getModelName() : null;

        return new GuestServerSummaryResponse(
                server.getId(),
                server.getName(),
                server.getSystemUUID(),
                detail != null ? detail.getBoardModel().getVendor() : null,            // 도출
                detail != null ? detail.getBoardModel().getModelName() : null,
                deriveStatus(server, progress),                                          // 도출
                progress != null ? progress.currentPhase() : null,
                primaryNic != null ? primaryNic.getIpAddress() : null,
                server.getCreatedAt(),
                server.getLastSeenAt(),
                isContactActive(server.getLastSeenAt()),
                contactRemainingSeconds(server.getLastSeenAt()),
                progress != null ? progress.guestSilence(server.getDecommissionedAt()) : GuestSilence.NOT_EXPECTED,   // 목록 연결 표지의 재료

                specAvailable ? SpecGroupKey.of(boardModelName, spec) : null,   // U3-4 — 그룹 화면의 혼재 판정 입력
                specAvailable ? specLabelOf(boardModelName, spec) : null
        );
    }

    private GuestServerDetailResponse toDetail(
            GuestServer server, GuestServerDetail detail,
            List<HostNicBinding> nics, ProvisioningProgress progress, List<ProvisioningHistory> steps) {

        HardwareSpec hardwareSpec = detail == null ? null : parseTolerant(detail.getHardwareSpec(), HardwareSpec.class);
        RaidInventory raidInventory = detail == null ? null : displayNormalized(parseTolerant(detail.getRaidInventoryJson(),
                RaidInventory.class));
        GuestServerDetailResponse.Inventory inventory = (detail == null) ? null
                : new GuestServerDetailResponse.Inventory(
                detail.getBoardModel().getVendor(),            // 도출
                detail.getBoardModel().getId(),                // U3-5-a — 하드웨어 대조의 한쪽
                detail.getBoardModel().getModelName(),
                detail.getBoardSerial(),
                detail.getDiscoveryStage(),
                hardwareSpec,
                parseTolerant(detail.getSoftwareSpec(), SoftwareSpec.class),
                detail.getBmcIp(),
                detail.getBmcMac(),
                raidInventory,
                osVisibleDisksOf(hardwareSpec, raidInventory));

        GuestServerDetailResponse.RaidPlanPreview raidPlan = raidPlanPreviewOf(server.getId(),
                inventory == null ? null : inventory.raidInventory());
        List<GuestServerDetailResponse.RaidVolumeView> raidVolumes = raidVolumeViewsOf(server.getId());

        List<GuestServerDetailResponse.Nic> nicResponses = nics.stream()
                .map(n -> new GuestServerDetailResponse.Nic(
                        n.getMacAddress(),
                        n.getIpAddress(),
                        n.getIpSource(),
                        n.getHostname(),
                        n.isPrimary(),
                        n.getBondGroup(),
                        n.getCreatedAt()))   // 바인딩 시각 = createdAt(옛 bounded_at 흡수)
                .toList();

        GuestServerDetailResponse.Progress progressResponse = (progress == null) ? null
                : new GuestServerDetailResponse.Progress(
                progress.currentPhase(),
                progress.getLastTransitionAt(),
                progress.getStartedAt(),
                progress.getFailedAt(),
                deriveFailedStep(progress, steps),
                progress.getCompletedAt(),
                // 버튼 노출 4종 전부 서버 가드와 같은 도메인 메서드 SSOT (UI 차단 조건 = 서버 가드 조건)
                progress.isStartableWith(server.getDecommissionedAt()),
                progress.isManualFailable(server.getDecommissionedAt()),
                retryPolicy.isRetryable(progress, steps),
                retryPolicy.blockOf(progress, steps).orElse(null),
                progress.isDisruptionBlocked(),
                progress.isRetryBootBlocked(),
                progress.guestSilence(server.getDecommissionedAt()));

        List<GuestServerDetailResponse.Step> stepResponses = steps.stream()
                .filter(s -> !s.isOperatorMarkOverlapping(steps))   // HF63 — 같은 사건의 두 번째 줄을 접는다(원장 · 실패 지점 판독은 그대로)
                .map(s -> new GuestServerDetailResponse.Step(
                        s.phase(),                                 // 도출 (stepCode.getPhaseType())
                        s.getStepCode(),
                        s.getStatus(),
                        s.getStartedAt(),
                        s.getFinishedAt(),
                        ScreenNote.of(s.displayNote()),            // E2-4 R5 — detail 우선 · origin 폴백 · S22-3 화면용 다듬기
                        FlashEvent.of(s).map(event -> event.nameOf(s)).orElse(null)))
                .toList();

        // 굽기 계획은 한 번만 푼다. 갱신 계획과 굽기 구간 문구가 같은 판정을 본다.
        Optional<FirmwareResolution> firmware = firmwareResolutionProvider.resolveFor(server.getId());

        return new GuestServerDetailResponse(
                server.getId(),
                server.getName(),
                server.getModelName(),
                server.getSerialNumber(),
                server.getSystemUUID(),
                server.systemUUIDSuffix(),
                powerBlockReasonOf(server, progress, inventory),
                server.getMemo(),
                deriveStatus(server, progress),                    // 도출
                server.getDecommissionedAt(),
                server.getCreatedAt(),
                server.getUpdatedAt(),
                toContact(server.getLastSeenAt()),
                inventory,
                nicResponses,
                progressResponse,
                firmwarePlanOf(firmware, server, progress, steps),
                firmwareFlashOf(server, detail, progress, steps, firmware.orElse(null)),
                firmwareSettingOf(server, detail, progress, steps),
                osInstallOf(server, progress, steps),
                raidPlan,
                raidVolumes,
                stepResponses,
                stallOf(server, progress)
        );
    }

    /**
     * 워커가 이 서버를 연달아 처리하지 못하고 있으면 그 사실을 싣는다. 알릴 만큼 이어졌고 운영 상태가 프로비저닝 중일 때만이다.
     * 마지막 전이 앞에 쌓인 실패는 싣지 않는다. 재시도로 다시 시작한 서버에 그 전의 실패가 남아 있을 수 있다.
     */
    private GuestServerDetailResponse.Stall stallOf(GuestServer server, ProvisioningProgress progress) {
        if (deriveStatus(server, progress) != GuestServerStatus.PROVISIONING) {
            return null;
        }
        return workerStallBoard.of(server.getId())
                .filter(com.example.serverprovision.execution.engine.WorkerStallBoard.Stall::persistent)
                .filter(stall -> stall.sinceLastTransitionOf(progress))
                .map(stall -> new GuestServerDetailResponse.Stall(stall.since()))
                .orElse(null);
    }

    /**
     * OS 가시 디스크(lsblk) 행 — 조립 규칙은 {@link OsVisibleDiskRows} 가 SSOT(2026-09-17). RAID 볼륨과 짝이 맞는 장치는
     * 볼륨 이름과 함께 <b>멤버 물리 디스크</b>의 종류 · 전송(CLI 보고)을 보인다 — lsblk 의 tran 은 카드가 내미는 전송(SAS)이라
     * SATA SSD 가 SAS 로 보이던 것(CRA3338 · 9361-8i)의 정정. 수집 불가 값은 띄우지 않는다는 사용자 지시는 유지.
     */
    private List<GuestServerDetailResponse.OsVisibleDisk> osVisibleDisksOf(HardwareSpec spec, RaidInventory raidInventory) {
        // 조립 규칙은 OsVisibleDiskRows 가 SSOT(2026-09-17) — RAID 볼륨 행은 멤버 물리 디스크의 종류 · 전송을 쓴다.
        return OsVisibleDiskRows.of(spec, raidInventory);
    }

    /**
     * 저장본 소급 표시 정규화 — 파서의 사람 단위 개정(humanFromMb) 이전에 저장된 인벤토리는 "NNN MB"
     * 원값이라 화면에 그대로 샌다(실기 2026-09-01 검수). 표시 직전에 같은 규칙으로 치환한다 — 매칭
     * 파싱(RaidReportedSize)은 두 형식을 모두 읽으므로 계획 미리보기에도 안전하다.
     */
    private com.example.serverprovision.execution.engine.raid.RaidInventory displayNormalized(
            com.example.serverprovision.execution.engine.raid.RaidInventory inventory) {
        if (inventory == null) {
            return null;
        }
        return new com.example.serverprovision.execution.engine.raid.RaidInventory(
                inventory.card(),
                inventory.disks().stream().map(d -> new com.example.serverprovision.execution.engine.raid.RaidPhysicalDisk(
                        d.slot(), d.type(), d.transport(), normalizeMb(d.size()), d.state(),
                        d.model(), d.serial(), d.volumeRef())).toList(),
                inventory.volumes().stream().map(v -> new com.example.serverprovision.execution.engine.raid.RaidExistingVolume(
                        v.id(), v.level(), normalizeMb(v.size()), v.state(), v.name(),
                        v.memberSlots(), v.wwn())).toList());
    }

    private String normalizeMb(String size) {
        if (size == null || !size.endsWith(" MB")) {
            return size;
        }
        return com.example.serverprovision.execution.engine.raid.RaidInventoryParser
                .humanFromMb(size.substring(0, size.length() - 3).trim());
    }

    /**
     * RAID 구성 계획 미리보기(E3.5-2) — 저장 없이 조회 때마다 재산출한다(SSOT = RaidPlanner, drift 0).
     * 기존 볼륨이 있으면 "보존 / 파괴" 축이 정의서에 생기기 전까지(E3.5-4) 두 갈래를 병기한다.
     */
    private GuestServerDetailResponse.RaidPlanPreview raidPlanPreviewOf(UUID serverId, RaidInventory raidInventory) {
        if (raidInventory == null) {
            return null;
        }
        // 카드 대조 예고(E3.5-5-a D5) — 집행 대조와 같은 순수 판정. 진단 시점 인벤토리가 있으면 개시 전에 보인다.
        GuestServerDetailResponse.RaidCardCheck cardCheck = cardCheckOf(serverId, raidInventory);
        // 3분기(E3.5-4 결정 3 · Q2): 축 명시 = 그 정책 단일 / 축 null + 외부 볼륨 = 두 갈래 병기 /
        // 축 null + 잔여·무볼륨 = 정책 무관 단일. 분기 기준은 실행 판정과 같은 외부 볼륨(isProvisionOwned)이다.
        Optional<RaidExistingConfigPolicy> declared = raidConfigurationResolutionProvider.policyOf(serverId);
        if (declared.isPresent()) {
            String label = declared.get() == RaidExistingConfigPolicy.PRESERVE ? "보존 정책" : "파괴 정책";
            return raidConfigurationResolutionProvider
                    .planFor(serverId, raidInventory, declared.get())
                    .map(outcome -> new GuestServerDetailResponse.RaidPlanPreview(false,
                            List.of(branchOf(label, outcome)), cardCheck))
                    .orElse(null);
        }
        boolean hasForeign = raidInventory.volumes().stream()
                .anyMatch(v -> !v.isProvisionOwned());
        if (!hasForeign) {
            return raidConfigurationResolutionProvider
                    .planFor(serverId, raidInventory, RaidExistingConfigPolicy.DESTROY)
                    .map(outcome -> new GuestServerDetailResponse.RaidPlanPreview(false,
                            List.of(branchOf("정책 무관", outcome)), cardCheck))
                    .orElse(null);
        }
        Optional<RaidPlanOutcome> destroy = raidConfigurationResolutionProvider
                .planFor(serverId, raidInventory, RaidExistingConfigPolicy.DESTROY);
        Optional<RaidPlanOutcome> preserve = raidConfigurationResolutionProvider
                .planFor(serverId, raidInventory, RaidExistingConfigPolicy.PRESERVE);
        if (destroy.isEmpty() || preserve.isEmpty()) {
            return null;   // 창 밖 — 활성 할당이 없거나 정의서에 RAID 구성 단계가 없다
        }
        return new GuestServerDetailResponse.RaidPlanPreview(true,
                List.of(branchOf("파괴 시", destroy.get()), branchOf("보존 시", preserve.get())), cardCheck);
    }

    /** 지정 카드(활성 할당) × 관측 카드(저장 인벤토리) — 판정 SSOT 는 RaidCardMatch.judge(집행과 공유). */
    private GuestServerDetailResponse.RaidCardCheck cardCheckOf(UUID serverId, RaidInventory raidInventory) {
        com.example.serverprovision.execution.engine.raid.RaidConfigurationTarget target =
                raidConfigurationResolutionProvider.resolveFor(serverId).orElse(null);
        return new GuestServerDetailResponse.RaidCardCheck(
                com.example.serverprovision.execution.engine.raid.RaidCardMatch.judge(target, raidInventory),
                target == null ? null : target.raidCardId(),
                target == null ? null : target.cardModelName(),
                target == null ? null : target.pciSubsystemId(),
                raidInventory.card() == null ? null : raidInventory.card().pciSubsystemId());
    }

    /** 검증 통과 실물(E3.5-4) — 계획(파생 · 무저장)과 달리 raid_volume 표에 기록된 현재 실물이다. */
    private List<GuestServerDetailResponse.RaidVolumeView> raidVolumeViewsOf(UUID serverId) {
        return raidVolumeRepository.findAllByGuestServer_Id(serverId).stream()
                .map(v -> new GuestServerDetailResponse.RaidVolumeView(
                        v.getName(),
                        v.getRaidLevel() == null ? "RAID 미구성" : v.getRaidLevel().getDisplayName(),
                        memberSlotsDisplay(v.getMemberSlotsJson()),
                        formatDecimalBytes(v.getUsableBytes()),
                        v.getVolumeRole(),
                        v.getState(),
                        v.getWwn()))
                .toList();
    }

    private String memberSlotsDisplay(String memberSlotsJson) {
        if (memberSlotsJson == null) {
            return "";
        }
        try {
            return String.join(", ", objectMapper.readValue(memberSlotsJson, String[].class));
        } catch (RuntimeException e) {
            return memberSlotsJson;   // 손상 관용 — 원문 그대로
        }
    }

    /** 계획 볼륨의 레벨 칸 — 스팬 구성 볼륨은 "RAID10 · 스팬 3 × 2대"(R17-1). */
    private static String plannedLevelDisplay(com.example.serverprovision.execution.engine.raid.PlannedVolume v) {
        if (v.span() == null) {
            return v.level().getDisplayName();
        }
        return v.level().getDisplayName() + ", 스팬 " + v.span().spansOf(v.memberSlots().size())
                + " × " + v.span().value() + "대";
    }

    private GuestServerDetailResponse.RaidPlanBranch branchOf(String label, RaidPlanOutcome outcome) {
        if (outcome instanceof RaidPlanRejection rejection) {
            return new GuestServerDetailResponse.RaidPlanBranch(label, rejection.code(), rejection.detail(),
                    false, List.of(), List.of(), List.of(), List.of(), null);
        }
        RaidPlan plan = (RaidPlan) outcome;
        return new GuestServerDetailResponse.RaidPlanBranch(label, null, null,
                plan.deleteExistingFirst(),
                plan.volumes().stream().map(v -> new GuestServerDetailResponse.PlannedVolumeView(
                        v.name(), plannedLevelDisplay(v), String.join(", ", v.memberSlots()),
                        formatDecimalBytes(v.usableBytes()), v.role(), v.vdParameters())).toList(),
                plan.passthroughs().stream().map(p -> new GuestServerDetailResponse.PlannedPassthroughView(
                        p.slot(), formatDecimalBytes(p.usableBytes()), p.role())).toList(),
                plan.unassigned().stream().map(u -> new GuestServerDetailResponse.UnassignedDiskView(
                        u.slot(), u.size(), u.reason())).toList(),
                plan.ruleOutcomes().stream().map(r -> new GuestServerDetailResponse.RuleOutcomeView(
                        r.ruleNo(), r.ruleLabel(), r.matchedDisks(), r.consumedDisks(), r.volumeCount(),
                        r.consumedNothing())).toList(),
                plan.osAbsenceReason());
    }

    /** 유효 용량의 십진 표시(정의서 표기와 같은 결) — 479.6 GB · 4 TB. */
    // 최대 소수 둘째 자리(실기 2026-09-01 검수 — 1.92TB 가 1.9TB 로 뭉개졌다) · 뒤 0 은 다듬는다(2.00 → 2 · 1.90 → 1.9)
    private String formatDecimalBytes(long bytes) {
        double tb = bytes / 1_000_000_000_000.0;
        if (tb >= 1.0) {
            return stripTrailingZero(String.format("%.2f", tb)) + " TB";
        }
        return stripTrailingZero(String.format("%.2f", bytes / 1_000_000_000.0)) + " GB";
    }

    private String stripTrailingZero(String value) {
        if (!value.contains(".")) {
            return value;
        }
        value = value.replaceAll("0+$", "");
        return value.endsWith(".") ? value.substring(0, value.length() - 1) : value;
    }

    /**
     * 펌웨어 집행 진행 카드(E2-2 · E2-4) — 집행에 착수한 게스트만. 축별 진행에 더해 구간 문구(§3 진리표)와
     * 워커 하트비트를 싣는다. <b>축마다 한 줄</b>이라 한 축이 실패했을 때 다른 축이 어떻게 됐는지가 바로 읽힌다.
     */
    private GuestServerDetailResponse.FirmwareFlash firmwareFlashOf(
            GuestServer server, GuestServerDetail detail, ProvisioningProgress progress,
            List<ProvisioningHistory> steps, FirmwareResolution resolution) {
        if (progress == null) {
            return null;
        }
        List<ProvisioningHistory> flashRows = steps.stream()
                .filter(row -> FirmwareAxis.of(row.getStepCode()) != null)
                .toList();
        // 화면이 엔진과 같은 사실로 판정하게, 굽기 행이 쓰는 것과 같은 묶음을 만든다.
        // 굽기 수단은 있는지만 본다. 화면은 그 수단으로 BMC 를 부르지 않는다.
        FlashContext context = new FlashContext(server, progress, detail, steps, resolution,
                firmwareUpdateProviders.forServer(server, detail).orElse(null), LocalDateTime.now(clock));
        // 착수한 뒤인데 기록이 없는 서버는 아래의 판독으로 보낸다. 엔진이 그 구간에서 재는 한도가 착수 전과 다르다.
        boolean startedWithoutRows = progress.isFirmwarePhaseInProgress() && !context.holding() && !context.beforeStart();
        if (flashRows.isEmpty() && !startedWithoutRows) {
            // 원장 행 0 이어도 커서가 펌웨어 축이면 카드를 그린다(CP5 F-2) — 아니면 신원 확인이 막힌
            // 게스트가 카드 · 하트비트 · 사유 없이 통째로 어두워진다. 설정 phase 의 침묵 배너와 동형.
            return flashWaitingCard(context);
        }
        List<GuestServerDetailResponse.AxisFlash> axes = Arrays.stream(FirmwareAxis.values())
                .map(axis -> axisFlashOf(axis, flashRows, context))
                .toList();
        // 카드는 프로비저닝 전체가 아니라 이 단계의 상태를 묻는다. 뒤 단계의 진행과 실패를 이 단계의 것으로 읽으면
        // 굽기를 마친 서버에 꺼짐 안내가 뜨고, 개요의 국면 한 줄이 뒤 단계의 문구 대신 이 카드의 문구를 쓴다.
        // 회수한 서버는 워커가 지나친다. 진행 중으로 보이면 끝나지 않는 대기가 남는다.
        boolean running = progress.isFirmwarePhaseInProgress() && context.inExecutionWindow();
        // 꺼져 있다고 안내하는 것은 전원 기록이 그렇게 말할 때뿐이다. 실패의 사유로 미루어 짐작하면 켜져 있는 서버에도 안내가 뜬다.
        // 복귀 시한 만료는 뺀다. 전원을 켜려 한 뒤의 실패라 기록만으로 전원 상태를 말할 수 없다.
        boolean poweredOff = progress.isFirmwarePhaseFailure()
                && !failedBy(progress, flashRows, FlashLedger.RETURN_TIMEOUT)
                && powerLeftOff(server, flashRows);
        GuestServerDetailResponse.BmcContactView contact = bmcContactOf(context);
        StageView stage = flashStageOf(context, flashRows, contact);
        return new GuestServerDetailResponse.FirmwareFlash(running, axes, stage.text(), stage.timedWait(), contact,
                identitySerialMissing(context), observationTextOf(server.getId()), poweredOff);
    }

    /** 이번 실패의 사유가 이것인가. 실패 시각에 닫힌 기록만 본다. 재시도한 서버의 앞 시도 기록과 가른다. */
    private static boolean failedBy(ProvisioningProgress progress, List<ProvisioningHistory> rows, String reason) {
        return rows.stream().anyMatch(row -> reason.equals(row.flashFailureReason())
                && progress.getFailedAt().equals(row.getFinishedAt()));
    }

    /**
     * 전원을 끈 채로 남았는가. 굽기 단계의 전원 기록 가운데 마지막이 전원 차단이고, 그 뒤로 서버가 부팅해 온 적이 없을 때다.
     * 복귀의 증거는 부팅 요청의 도착이다. 진단 환경의 주기 접촉은 전원을 끄기 직전에도 오므로 증거가 못 된다.
     * 부팅 도착은 기록을 넣은 시각과 견준다. 기록의 시작 시각은 워커 주기가 시작한 때라 실제로 끈 때보다 이르다.
     */
    private static boolean powerLeftOff(GuestServer server, List<ProvisioningHistory> flashRows) {
        return lastPowerRecord(flashRows)
                .filter(row -> FlashLedger.POWER_OFF.equals(row.flashFailureReason()))
                .filter(off -> server.getLastBootAt() == null || !server.getLastBootAt().isAfter(writtenAt(off)))
                .isPresent();
    }

    /** 굽기 단계의 마지막 전원 기록. 전원 차단이나 전원 투입이다. 재시도한 서버는 이번 시도의 것이 마지막이다. */
    private static Optional<ProvisioningHistory> lastPowerRecord(List<ProvisioningHistory> flashRows) {
        return flashRows.stream()
                .filter(row -> FlashLedger.POWER_OFF.equals(row.flashFailureReason())
                        || FlashLedger.isPowerOnEvent(row.flashFailureReason()))
                .reduce((earlier, later) -> later);
    }

    /** 기록을 넣은 시각. 비어 있으면 시작 시각으로 본다. */
    private static LocalDateTime writtenAt(ProvisioningHistory row) {
        return row.getCreatedAt() != null ? row.getCreatedAt() : row.getStartedAt();
    }

    /** 구간 표시 한 벌. 문구와, 엔진이 그 구간에서 재는 시한(없으면 null). */
    private record StageView(String text, GuestServerDetailResponse.FlashWait timedWait) {
    }

    /** 착수 전 침묵(CP5 F-2) — 축 전부 대기 + 침묵 사유를 구간 문구 자리에 싣는다. */
    private GuestServerDetailResponse.FirmwareFlash flashWaitingCard(FlashContext context) {
        if (!context.progress().isFirmwarePhaseInProgress()) {
            return null;   // 이 단계가 진행 중이 아니면 종전대로 카드가 없다.
        }
        List<GuestServerDetailResponse.AxisFlash> axes = Arrays.stream(FirmwareAxis.values())
                .map(a -> new GuestServerDetailResponse.AxisFlash(a.label(), AxisFlashState.PENDING, null, null))
                .toList();
        StageView stage = beforeStartStage(context);
        return new GuestServerDetailResponse.FirmwareFlash(context.inExecutionWindow(), axes, stage.text(), stage.timedWait(), bmcContactOf(context),
                identitySerialMissing(context), observationTextOf(context.server().getId()), false);
    }

    /**
     * 착수 전의 구간. 자원 대기 중이면 대기와 그 시한을 말하고, 아니면 워커가 전원을 끄기 전에 하는 신원 확인과 첫 접촉 한도를 말한다.
     * 자원이 막혔는데 아직 대기로 들어가지 않은 서버에는 대기의 문구만 내고 시한은 내지 않는다(워커의 다음 주기에 대기로 들어간다).
     * 굽기 수단이나 계획이 없는 서버에는 아무것도 내지 않는다.
     * 회수한 서버는 워커가 다루지 않으므로 구간도 시한도 없다.
     */
    private StageView beforeStartStage(FlashContext context) {
        if (!context.inExecutionWindow()) {
            return new StageView(null, null);
        }
        LocalDateTime since = context.progress().getLastTransitionAt();
        if (context.holding()) {
            return new StageView(RESOURCE_WAITING, waitOf(FlashWaitKind.RESOURCE_SHORTAGE, since, holdTtlPolicy.ttl(), context.now()));
        }
        if (context.awaitingResources()) {
            // 워커의 다음 주기에 대기로 들어간다. 그때부터 대기 시한이 돈다.
            return new StageView(RESOURCE_WAITING, null);
        }
        if (context.blockedBeforeStart()) {
            // 굽기 수단이나 굽기 계획이 없다. 워커가 지나치고 아무것도 재지 않는다.
            return new StageView(null, null);
        }
        FirmwareAxis cursorAxis = FirmwareAxis.of(context.progress().getCurrentStep());
        return new StageView(IDENTITY_CHECKING, waitOf(context.identityWait(), since,
                flashTimeoutPolicy.identityLimit(context.beforeStart(), cursorAxis), context.now()));
    }

    private static GuestServerDetailResponse.FlashWait waitOf(FlashWaitKind kind, LocalDateTime since,
                                                              java.time.Duration limit, LocalDateTime now) {
        return since == null ? null : GuestServerDetailResponse.FlashWait.of(kind, since.plus(limit), now);
    }

    /**
     * 굽기 단계의 BMC 접촉 상황. 엔진이 BMC 를 부르지 않는 구간에서는 없다. 그런 구간에 앞 구간의 기록을 보이면 지금의 일처럼 읽힌다.
     * 상태 판정은 접촉 기록판이 하고, 대기의 기점과 BMC 재기동 판독은 엔진과 같은 묶음에서 읽는다.
     */
    private GuestServerDetailResponse.BmcContactView bmcContactOf(FlashContext context) {
        ProvisioningProgress progress = context.progress();
        // 보드 시리얼이 없으면 엔진이 신원 확인을 보내지 않는다. 그 전에 적힌 기록을 보이면 다시 시도하는 것처럼 읽힌다.
        if (!progress.isFirmwarePhaseInProgress() || !context.inExecutionWindow()
                || context.holding() || context.blockedBeforeStart() || identitySerialMissing(context)) {
            return null;
        }
        BmcContact contact = bmcContactBoard.of(context.server().getId()).orElse(null);
        BmcContactStatus status = bmcContactBoard.statusOf(contact, progress.getLastTransitionAt(),
                context.bmcRebootExpected(bmcContactBoard.rebootGrace()), context.now());
        // 원장의 단절 줄과 같은 판정으로 재기동 구간을 가린다. 경고로 넘어가면 예정된 침묵이 아니므로 가리지 않는다.
        boolean rebootingAfterFlash = status == BmcContactStatus.RETRYING
                && context.bmcRebootingAfterFlash(bmcContactBoard.rebootGrace());
        return new GuestServerDetailResponse.BmcContactView(status,
                contact == null ? null : contact.lastReachedAt(), status.lost() ? contact.unreachableSince() : null,
                rebootingAfterFlash);
    }

    /** 착수 전 신원 확인이 보드 시리얼이 없어 보내지지 않는 상태인가. 엔진은 이대로 첫 접촉 한도에 실패로 닫는다. */
    private static boolean identitySerialMissing(FlashContext context) {
        return context.progress().isFirmwarePhaseInProgress() && context.inExecutionWindow()
                && context.beforeStart() && !context.blockedBeforeStart() && !context.detail().hasBoardSerial();
    }

    /**
     * 착수한 뒤의 신원 확인이 닿지 못하는 동안 엔진의 가드가 실패로 닫는 시각. 닿고 있으면 엔진이 곧 넘어가므로 없다.
     * 한도와 기점은 가드와 같은 식이다.
     */
    private Optional<LocalDateTime> recontactDeadline(FlashContext context, GuestServerDetailResponse.BmcContactView contact,
                                                      FirmwareAxis guardAxis) {
        if (contact == null || !contact.lost()) {
            return Optional.empty();
        }
        return Optional.of(context.progress().getLastTransitionAt()
                .plus(flashTimeoutPolicy.identityLimit(context.beforeStart(), guardAxis)));
    }

    /** 가드만 시한을 재는 구간의 표시. 닿지 못하는 동안에는 다음 일의 예고 대신 재확인과 그 시한을 말한다. */
    private static StageView guardedStage(String soonText, Optional<LocalDateTime> recontactDeadline, LocalDateTime now) {
        return recontactDeadline
                .map(deadline -> new StageView(IDENTITY_RECHECKING,
                        GuestServerDetailResponse.FlashWait.of(FlashWaitKind.BMC_RECONTACT, deadline, now)))
                .orElseGet(() -> new StageView(soonText, null));
    }

    /**
     * 전원 투입 단계가 실패로 닫는 시각. 복귀 시한은 늘 걸려 있고, BMC 에 닿지 못하는 동안에는 가드의 한도도 걸린다.
     * 엔진은 복귀 시한을 먼저 보고 가드를 부르므로 둘 가운데 이른 쪽이 먼저 닫는다.
     */
    private GuestServerDetailResponse.FlashWait powerOnStepWait(FlashContext context, Optional<LocalDateTime> recontactDeadline) {
        LocalDateTime returnDeadline = context.returnWaitSince().plus(flashTimeoutPolicy.returnLimit());
        return recontactDeadline.filter(deadline -> deadline.isBefore(returnDeadline))
                .map(deadline -> GuestServerDetailResponse.FlashWait.of(context.identityWait(), deadline, context.now()))
                .orElseGet(() -> GuestServerDetailResponse.FlashWait.of(FlashWaitKind.SERVER_RETURN, returnDeadline, context.now()));
    }

    /**
     * 설정 단계의 침묵 대기 사유 한 줄. BMC 를 부르지 않고 DB 사실(기점, 시한, 보드 시리얼 유무)로만 만든다.
     * 굽기 단계는 이 문장을 쓰지 않고 {@link #beforeStartStage} 가 구간 문구와 남은 시간으로 따로 보인다.
     */
    private String identityWaitingReason(GuestServerDetail detail, LocalDateTime since, java.time.Duration limit) {
        long remain = flashTimeoutPolicy.remainingMinutes(since, limit, LocalDateTime.now(clock));
        StringBuilder reason = new StringBuilder("BMC 신원을 확인하는 중입니다. " + remain + "분 안에 응답이 없으면 실패로 바뀝니다.");
        if (detail == null || !detail.hasBoardSerial()) {
            reason.append(" 보드 시리얼이 없어 신원을 대조할 수 없습니다. 진단을 다시 수집해야 합니다.");
        }
        return reason.toString();
    }

    /**
     * 굽기 구간의 문구. 판정 재료는 원장, 진행 상태, 굽기 계획이고 엔진과 같은 묶음({@code FlashContext})으로 읽는다.
     * 복귀 대기의 기점과 시한도 엔진({@code FlashContext.returnWaitSince}, {@code PowerOnStep})과 같은 식이다.
     */
    private StageView flashStageOf(FlashContext context, List<ProvisioningHistory> flashRows,
                                   GuestServerDetailResponse.BmcContactView contact) {
        ProvisioningProgress progress = context.progress();
        LocalDateTime now = context.now();
        if (progress.isFirmwarePhaseFailure()) {
            return new StageView(null, null);   // 6행. 이 단계의 실패는 기존 실패 표시(배지와 사유 행)가 맡는다.
        }
        if (!progress.isFirmwarePhaseInProgress()) {
            // 5행. 이 단계를 지났다. 커서가 뒤 단계에 있거나(그 단계의 실패도 여기 든다), 이 단계가 마지막이라 커서가 굽기 step 에 머문 채 완료됐다.
            // S22-3 — 다음 단계가 무엇인지는 레일과 패널 머리가 말하므로 이 줄은 사실만 남긴다(SD-213 · 215 · 216).
            return new StageView("반영 확인 완료", null);
        }
        if (!context.inExecutionWindow()) {
            return new StageView(null, null);   // 회수한 서버다. 워커가 다루지 않으므로 다음에 할 일을 말하지 않는다(HF71).
        }
        if (context.holding() || context.beforeStart()) {
            // 착수 전이다. 재시도한 서버는 앞 시도의 기록이 남아 있지만 워커가 다음에 하는 일은 기록이 없는 서버와 같다.
            return beforeStartStage(context);
        }
        Optional<ProvisioningHistory> openRow = flashRows.stream()
                .filter(ProvisioningHistory::isOpen)
                .reduce((a, b) -> b);
        if (openRow.isPresent()) {                 // 1행 — 기점은 엔진(PollFlashTaskStep)과 같은 행 startedAt
            FirmwareAxis axis = FirmwareAxis.of(openRow.get().getStepCode());
            // 작업 경로가 없으면 굽기 요청의 결과를 아직 모른다. BMC 가 굽는지 확인되기 전에는 굽는 중이라고 말하지 않는다.
            String taskPath = openRow.get().flashTaskPath();
            // 문구는 펌웨어 이름으로 시작한다. 개요의 국면 한 줄이 그렇지 않은 문구 앞에 '굽는 중' 을 붙이기 때문이다.
            String text = axis.label() + (taskPath == null || taskPath.isBlank() ? " 굽기 시작을 확인하는 중" : " 굽는 중");
            return new StageView(text, waitOf(FlashWaitKind.FLASHING, openRow.get().getStartedAt(),
                    flashTimeoutPolicy.limitFor(axis), now));
        }
        FirmwareAxis cursorAxis = FirmwareAxis.of(progress.getCurrentStep());
        if (context.nextUntouchedAxis().isPresent()) {
            // 1b행. 굽기 사이의 간극이다. 다음에 실제로 구울 펌웨어의 이름을 쓴다. 남은 것이 모두 건너뛸 것이면 다음 일은 전원 투입이다.
            // 건너뛸 것만 남았으면 엔진이 BMC 를 부르지 않고 지나가므로 재확인 시한이 없다.
            Optional<FirmwareAxis> next = context.nextAxisToFlash();
            return next.map(axis -> guardedStage(axis.label() + " 굽기를 곧 시작합니다", recontactDeadline(context, contact, axis), now))
                    .orElseGet(() -> new StageView(POWER_ON_SOON, null));
        }
        Optional<LocalDateTime> recontact = recontactDeadline(context, contact, cursorAxis);
        if (!context.guestReturned()) {
            // 마지막 전원 기록으로 본다. 재시도한 서버는 앞 시도의 전원 투입 기록이 남아 있다.
            boolean powerOnIssued = lastPowerRecord(flashRows)
                    .filter(row -> FlashLedger.isPowerOnEvent(row.flashFailureReason())).isPresent();
            if (powerOnIssued) {
                return new StageView("전원을 켜고 서버 복귀를 기다리는 중", powerOnStepWait(context, recontact));   // 3행
            }
            return recontact.isPresent()
                    ? new StageView(IDENTITY_RECHECKING, powerOnStepWait(context, recontact))
                    : new StageView(POWER_ON_SOON, null);   // 2행
        }
        return guardedStage("버전을 곧 확인합니다", recontact, now);   // 4행
    }

    /** 워커 하트비트 문자열(E2-4 Q2) — "HH:mm:ss 확인 — …". 재기동 직후엔 null(다음 주기가 채운다). */
    private String observationTextOf(UUID serverId) {
        return workerObservations.latestOf(serverId)
                .map(o -> o.at().format(OBSERVATION_TIME) + " 확인: " + o.note())
                .orElse(null);
    }

    /**
     * 한 축의 진행 — 그 축의 마지막 원장 행이 곧 상태다(D-4, 저장된 진행 상태를 따로 두지 않는다).
     *
     * <p>단 <b>phase 수준 사건</b>(복귀 시한 만료 · 신원 불일치 · BMC 도달 불가 · 전원 사건 · 자원 대기 시한 만료)의 행은 제외한다.
     * 그 기록은 "실패 지점 = 커서" 규약에 따라 커서 step 자리에 남을 뿐 그 축의 결과가 아니라서,
     * 함께 세면 이미 성공한 축이 실패로 뒤집혀 보인다(CP5 F-2).</p>
     */
    private GuestServerDetailResponse.AxisFlash axisFlashOf(FirmwareAxis axis, List<ProvisioningHistory> flashRows,
                                                            FlashContext context) {
        ProvisioningHistory last = flashRows.stream()
                .filter(row -> row.getStepCode() == axis.getStep())
                .filter(row -> !FlashLedger.isPhaseLevel(row.flashFailureReason()))
                .reduce((first, second) -> second)
                .orElse(null);
        if (last == null) {
            return new GuestServerDetailResponse.AxisFlash(axis.label(), AxisFlashState.PENDING, null, null);
        }
        // 이름과 버전은 굽기 기록에서 읽는다. 반영 확인 실패처럼 그 뒤에 붙는 기록에는 무엇을 구웠는지가 없다.
        ProvisioningHistory flashed = context.flashRowOf(axis).orElse(last);
        String display = flashedDisplayOf(flashed);
        AxisFlashState state = AxisFlashState.of(last.getStatus());
        // 굽는 중인 축에만 BMC 진행률(인메모리 게시판 · 2026-09-17)을 얹는다 — 축은 한 번에 하나만 굽는다.
        Integer percent = state == AxisFlashState.RUNNING
                ? flashProgressBoard.latestOf(context.server().getId()).map(p -> p.percent()).orElse(null) : null;
        return new GuestServerDetailResponse.AxisFlash(axis.label(), state, display, ScreenNote.of(last.flashDetail()), percent);
    }

    /**
     * 설정 phase 의 집행 현황(E2-4 R1) — 설정 축 원장 행이 있거나 커서가 설정 축일 때만.
     * 재료는 원장 meta(작성과 같은 {@code SettingLedger} 판독)와 접촉 시각뿐 — BMC 호출 0(D-6).
     */
    private GuestServerDetailResponse.FirmwareSetting firmwareSettingOf(
            GuestServer server, GuestServerDetail detail, ProvisioningProgress progress,
            List<ProvisioningHistory> steps) {
        if (progress == null) {
            return null;
        }
        List<ProvisioningHistory> settingRows = steps.stream()
                .filter(row -> SettingAxis.of(row.getStepCode()).isPresent())
                .toList();
        SettingAxis cursorAxis = SettingAxis.of(progress.getCurrentStep()).orElse(null);
        if (settingRows.isEmpty() && cursorAxis == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<GuestServerDetailResponse.AxisSetting> axes = Arrays.stream(SettingAxis.values())
                .map(axis -> axisSettingOf(axis, settingRows, server.getLastSeenAt(), now))
                .toList();
        return new GuestServerDetailResponse.FirmwareSetting(axes,
                settingWaitingReason(server, detail, progress, settingRows, cursorAxis, now));
    }

    /** 설정 축 한 줄 — RUNNING 행의 세부 국면(PATCH · 재부팅 복귀 · readback · Bond 재접속)은 meta 가 말한다. */
    private GuestServerDetailResponse.AxisSetting axisSettingOf(SettingAxis axis, List<ProvisioningHistory> rows,
                                                                LocalDateTime lastSeenAt, LocalDateTime now) {
        ProvisioningHistory last = rows.stream()
                .filter(r -> r.getStepCode() == axis.getStep())
                .reduce((first, second) -> second)
                .orElse(null);
        if (last == null) {
            return new GuestServerDetailResponse.AxisSetting(axis.name(), AxisFlashState.PENDING,
                    null, null, null, null);
        }
        AxisFlashState state = AxisFlashState.of(last.getStatus());
        String stage = null;
        String remain = null;
        String itemsProgress = null;
        if (state == AxisFlashState.RUNNING) {
            if (axis == SettingAxis.BIOS) {
                LocalDateTime rebootAt = settingLedger.rebootAtOf(last);
                if (rebootAt == null) {
                    stage = "설정 값을 쓰는 중";
                } else if (lastSeenAt != null && lastSeenAt.isAfter(rebootAt)) {
                    stage = "재부팅 뒤 설정 값을 확인하는 중";
                } else {
                    stage = "재부팅 뒤 서버 복귀를 기다리는 중";
                    remain = settingRemainingText(rebootAt, now);
                }
            } else {
                LocalDateTime bondAt = settingLedger.bondAtOf(last);
                if (bondAt != null) {
                    stage = "Bond 재구성 뒤 BMC 재접속을 기다리는 중";
                    remain = settingRemainingText(bondAt, now);
                } else {
                    long applied = settingLedger.itemsOf(last).values().stream()
                            .filter(v -> v.startsWith(SettingLedger.APPLIED)).count();
                    itemsProgress = applied + "/" + BmcSettingItem.values().length + " 적용";
                    stage = "표준 항목 적용 중";
                }
            }
        }
        return new GuestServerDetailResponse.AxisSetting(axis.name(), state, stage, remain,
                itemsProgress, ScreenNote.of(last.displayNote()));
    }

    /**
     * 설정 축의 복귀 대기 남은 시간. 굽기 구간과 같은 꼴로 시한 시각을 함께 적는다(HF69, DESIGN.md 7절 시한이 있는 대기).
     * 시한이 지났으면 적지 않는다.
     */
    private String settingRemainingText(LocalDateTime since, LocalDateTime now) {
        LocalDateTime deadline = since.plus(flashTimeoutPolicy.returnLimit());
        return RemainingTimeText.isOver(deadline, now) ? null : RemainingTimeText.until(deadline, now);
    }

    /**
     * 침묵 대기의 사유(E2-4 R6 · E3-3 O-1) — 커서가 설정 축인데 열린 행이 없으면 워커가 BMC 신원 확인을
     * 반복 중이다. BMC 를 부르지 않고 DB 사실(커서 · 시한 · 보드 시리얼 유무)로만 문구를 만든다(D-6).
     */
    private String settingWaitingReason(GuestServer server, GuestServerDetail detail, ProvisioningProgress progress,
                                        List<ProvisioningHistory> rows, SettingAxis cursorAxis, LocalDateTime now) {
        if (cursorAxis == null || !progress.isInExecutionWindow(server.getDecommissionedAt())) {
            return null;
        }
        boolean open = rows.stream().anyMatch(r -> r.getStepCode() == cursorAxis.getStep() && r.isOpen());
        if (open) {
            return null;
        }
        return identityWaitingReason(detail, progress.getLastTransitionAt(), flashTimeoutPolicy.returnLimit());
    }

    /**
     * 펌웨어 판정 카드(E2-1-b) — 해석을 부수효과 없이 한 번 돌려 화면에 싣는다. 저장된 값이 아니라
     * 조회 시점의 재계산이므로 자원이 되살아나면 새로고침만으로 카드가 바뀐다. 대기 중이면 시한까지
     * 남은 시간을 함께 준다(기점 = 대기 진입이 찍은 lastTransitionAt).
     */
    private GuestServerDetailResponse.FirmwarePlan firmwarePlanOf(Optional<FirmwareResolution> firmware,
                                                                   GuestServer server, ProvisioningProgress progress,
                                                                   List<ProvisioningHistory> steps) {
        return firmware
                .map(resolution -> new GuestServerDetailResponse.FirmwarePlan(
                        resolution.grade(),
                        planAxisOf(FirmwareAxis.BIOS, resolution, steps),
                        planAxisOf(FirmwareAxis.BMC, resolution, steps),
                        progress != null && progress.isWaitingForResources(server.getDecommissionedAt()),
                        holdRemainingMinutes(progress)))
                .orElse(null);
    }

    /** 서버 상세의 OS 설정 패널. 첫 부팅 판정을 아직 받지 않았으면 비어 있다(E4-1-b-7). */
    @Transactional(readOnly = true)
    public Optional<OsSettingOutcomeResponse> findOsSettingOutcome(UUID guestServerId) {
        return osSettingLedger.latestOf(guestServerId).map(OsSettingOutcomeResponse::of);
    }

    /**
     * OS 설치 카드(E4-1-a-3 R5, E4-1-b-4-2 에서 계열 공통). 카드의 계열은 마지막 OS 설치 행을 적은 설치기, 없으면 정의서를 맡는
     * 설치기다. 준비도는 게이트와 같은 판정(맡을 설치기가 없으면 "지원하지 않습니다")이고, 진행은 상세가 이미 로드한 원장 목록에서
     * 읽는다(추가 쿼리 0). 완료 행은 뒤 단계(OS 설정)의 실패와 무관하게 완료로 보이고, 실패 행은 이번 실패(회수된 서버는 회수)와 같은
     * 시각에 닫힌 행만 집는다(재시도 뒤 지난 시도의 사유를 보이지 않는다). 정의서에 OS 설치 단계가 없고 OS 설치 행도 없으면 null — 화면은 카드를 그리지 않는다.
     */
    private GuestServerDetailResponse.OsInstall osInstallOf(GuestServer server, ProvisioningProgress progress,
                                                            List<ProvisioningHistory> steps) {
        UUID id = server.getId();
        Optional<ProvisioningHistory> latest = steps.stream()
                .filter(s -> s.getStepCode() == ProvisioningPhaseStep.OS_INSTALLING)
                .filter(s -> osInstallingExecutor.ownerOf(s).isPresent())
                .reduce((first, second) -> second);
        Optional<OsFamilyInstaller> installer = osInstallingExecutor.installerOf(id, latest);
        Optional<String> familyLabel = osFamilyNames.familyLabelOf(id);
        if (installer.isEmpty() && familyLabel.isEmpty()) {
            return null;
        }
        boolean failed = progress != null && progress.isFailed();
        Optional<OsInstallLedger> ledger = installer.map(OsFamilyInstaller::ledger);
        Optional<ProvisioningHistory> running = failed ? Optional.empty()   // 실패 전환 뒤 남은 열린 행(구 데이터)은 진행이 아니다
                : latest.filter(h -> h.getStatus() == ProvisioningStatus.RUNNING);
        Optional<ProvisioningHistory> completed = latest   // E4-1-a-4 — 완료 보고로 닫힌 행. 뒤 단계가 실패해도 설치는 끝났다
                .filter(h -> ledger.map(l -> l.isCompletedRow(h)).orElse(false));
        Optional<ProvisioningHistory> served = running.or(() -> completed);
        // 실패 전환(또는 회수)과 같은 now 로 닫힌 행 = 이번 실패(수동 전환 판독과 같은 짝). 회수는 진행 신호를 바꾸지 않고 행만 닫는다.
        LocalDateTime stoppedAt = failed ? progress.getFailedAt() : server.getDecommissionedAt();
        Optional<ProvisioningHistory> failedRow = stoppedAt == null ? Optional.empty()
                : latest.filter(h -> h.getStatus() == ProvisioningStatus.FAILED && stoppedAt.equals(h.getFinishedAt()));
        // 정의서에 OS 설치 단계가 없으면(할당 교체 등) 준비도를 보이지 않는다 — "다음 부팅에서 시작" 은 사실이 아니다.
        // 서빙 뒤 · 완료 뒤 · 실패 뒤에는 화면이 준비도를 그리지 않으므로 계산하지 않는다.
        PhaseReadiness readiness = progress == null || familyLabel.isEmpty() || served.isPresent() || failedRow.isPresent()
                ? null : osInstallingExecutor.readiness(server, progress);
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime servedAt = served.flatMap(row -> ledger.map(l -> l.servedAtOf(row))).orElse(null);
        Optional<OsInstallTimeoutPolicy> policy = installer.map(OsFamilyInstaller::timeoutPolicy);
        boolean holding = progress != null && progress.isWaitingForResources(server.getDecommissionedAt())
                && progress.currentPhase() == ProvisioningPhase.OS_INSTALLING;
        ProvisioningPhase nextPhase = completed.flatMap(row -> phaseAfter(row, steps, progress)).orElse(null);
        boolean terminal = completed.isPresent() && nextPhase == null && progress != null && progress.isCompleted();
        return new GuestServerDetailResponse.OsInstall(
                familyLabel.orElse(null),
                readiness == null ? null : readiness.grade(),
                readiness == null ? List.of() : readiness.notes(),
                servedAt,
                served.flatMap(row -> ledger.map(l -> l.reentriesOf(row))).orElse(0),
                policy.map(OsInstallTimeoutPolicy::maxReentries).orElse(0),
                running.isEmpty() ? null : policy.map(p -> p.remainingMinutes(servedAt, now)).orElse(null),
                failedRow.flatMap(row -> ledger.map(l -> l.reasonOf(row))).orElse(null),
                failedRow.flatMap(row -> ledger.flatMap(l -> l.failureMessageOf(row))).orElse(null),
                failedRow.flatMap(row -> ledger.flatMap(l -> l.failureGuidanceOf(row))).orElse(null),
                holding,
                holding ? holdRemainingMinutes(progress) : 0L,
                completed.flatMap(row -> ledger.map(l -> l.completedAtOf(row))).orElse(null),
                terminal,
                nextPhase,
                osInstallCardAssemblers.detailOf(ledger.map(OsInstallLedger::origin),
                        new OsInstallCardAssembler.Context(id, latest, served, completed)));
    }

    /**
     * OS 설치 완료 뒤 실제로 이어진 phase — 완료 행 뒤에 적힌 첫 뒤 단계 행(같은 보고로 OS 설정까지 끝나 종단했어도 OS 설정이다).
     * 아직 행이 없으면 커서가 이미 옮겨 간 phase, 그것도 아니면 empty(종단이면 마지막 단계였다).
     */
    private static Optional<ProvisioningPhase> phaseAfter(ProvisioningHistory completedRow, List<ProvisioningHistory> steps,
                                                          ProvisioningProgress progress) {
        int at = steps.indexOf(completedRow);
        Optional<ProvisioningPhase> recorded = steps.subList(at + 1, steps.size()).stream()
                .map(s -> s.getStepCode().getPhaseType())
                .filter(phase -> phase.ordinal() > ProvisioningPhase.OS_INSTALLING.ordinal())
                .findFirst();
        return recorded.or(() -> progress == null || progress.isCompleted()
                || progress.currentPhase() == ProvisioningPhase.OS_INSTALLING
                ? Optional.empty() : Optional.of(progress.currentPhase()));
    }

    /**
     * 갱신 계획의 한 줄. 이미 구운 펌웨어는 자원의 지금 상태가 아니라 구운 사실을 말한다(HF70).
     * 다시 굽지 않을 펌웨어에 '쓸 수 없습니다' 가 남으면 진행하는 서버가 막힌 것처럼 읽힌다.
     */
    private static GuestServerDetailResponse.FirmwarePlan.Axis planAxisOf(FirmwareAxis axis, FirmwareResolution resolution,
                                                                          List<ProvisioningHistory> steps) {
        return FlashLedger.closedRowOf(steps, axis)
                .filter(row -> row.getStatus() == ProvisioningStatus.SUCCEEDED && row.isFlashRecord())
                .map(row -> new GuestServerDetailResponse.FirmwarePlan.Axis(true, row.flashTargetVersion(),
                        axis.label() + " " + flashedDisplayOf(row) + " 굽기 완료"))
                .orElseGet(() -> {
                    AxisResolution decided = axis.resolutionOf(resolution);
                    return new GuestServerDetailResponse.FirmwarePlan.Axis(
                            decided.isSelected(), decided.display(), decided.message(axis.label()));
                });
    }

    /** 굽기 기록이 말하는 펌웨어의 이름과 버전(E2-4 R7). 이름이 없는 옛 기록은 버전만이고, 굽기 기록이 아니면 null 이다. */
    private static String flashedDisplayOf(ProvisioningHistory row) {
        return AxisResolution.labelOf(row.flashResourceName(), row.flashTargetVersion());
    }

    private long holdRemainingMinutes(ProvisioningProgress progress) {
        return (progress == null || !progress.isHolding()) ? 0L
                : holdTtlPolicy.remainingMinutes(progress.getLastTransitionAt(), LocalDateTime.now(clock));
    }

    /**
     * 실패 지점 표시값 파생(ES-2 D-5) — 실패 시 커서 step 이 실패 지점이다. 단 운영자 수동 전환은
     * 게스트가 그 step 에서 실패한 것이 아니므로 null 을 공급해 화면이 '운영자 전환' 배지를 유지한다.
     * 판독 재료는 상세 응답이 이미 로드한 원장 목록(추가 쿼리 0) — 실패 시각과 짝이 되는 운영자 행.
     */
    private ProvisioningPhaseStep deriveFailedStep(ProvisioningProgress progress, List<ProvisioningHistory> steps) {
        if (!progress.isFailed()) {
            return null;
        }
        boolean manual = steps.stream().anyMatch(s -> s.getStatus() == ProvisioningStatus.FAILED
                && s.isOperatorOrigin() && progress.getFailedAt().equals(s.getFinishedAt()));
        return manual ? null : progress.getCurrentStep();
    }

    private GuestServerStatus deriveStatus(GuestServer server, ProvisioningProgress progress) {
        return GuestServerStatus.derive(progress, server.getDecommissionedAt());
    }

    // ─────────────────────────── E1-2 — 접촉 관찰 · 수집 JSON 관용 파싱 ───────────────────────────

    private GuestServerDetailResponse.Contact toContact(LocalDateTime lastSeenAt) {
        if (lastSeenAt == null) {
            return null;
        }
        long seconds = Math.max(0, Duration.between(lastSeenAt, LocalDateTime.now(clock)).getSeconds());
        boolean active = seconds <= CONTACT_ACTIVE_SECONDS;
        return new GuestServerDetailResponse.Contact(
                lastSeenAt, seconds, active, active ? CONTACT_ACTIVE_SECONDS - seconds : 0);
    }

    private boolean isContactActive(LocalDateTime lastSeenAt) {
        return lastSeenAt != null
                && Duration.between(lastSeenAt, LocalDateTime.now(clock)).getSeconds() <= CONTACT_ACTIVE_SECONDS;
    }

    /**
     * 연결 중 → 끊어짐 전이까지 남은 초(S7) — 침묵 전이는 발행 이벤트가 없어 브라우저가 이 값으로
     * 전이 예정 시각에 1회 재조회를 예약한다. 비연결이면 null(예약 불필요).
     */
    private Long contactRemainingSeconds(LocalDateTime lastSeenAt) {
        if (!isContactActive(lastSeenAt)) {
            return null;
        }
        long seconds = Math.max(0, Duration.between(lastSeenAt, LocalDateTime.now(clock)).getSeconds());
        return CONTACT_ACTIVE_SECONDS - seconds;
    }

    /** 저장 JSON → 수집 record 관용 파싱 — 해석 불가는 null(화면은 원장 원문 안내로 폴백). */
    private <T> T parseTolerant(String json, Class<T> type) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (RuntimeException e) {
            return null;
        }
    }
    /** 전원 조작을 막는 사유. 서버 자신의 사유, 진행 중인 BIOS 자료 수집, BMC 신원을 대조할 수 없는 상태 순서로 본다. */
    private String powerBlockReasonOf(GuestServer server, ProvisioningProgress progress,
                                      GuestServerDetailResponse.Inventory inventory) {
        String own = server.powerControlBlockReason(progress);
        return own != null ? own : biosCollectionGuard.powerAndRecallBlockReason(server.getId())
                .orElseGet(() -> inventory == null ? null : inventory.identityBlockReason());
    }

}
