package com.example.serverprovision.provisioning.setting.service;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.setting.service.reference.os.OsInstallTargetPolicy;
import com.example.serverprovision.execution.wininstall.catalog.InstallSourceSnapshot;
import com.example.serverprovision.execution.wininstall.catalog.WindowsImageCatalog;
import com.example.serverprovision.provisioning.setting.dto.request.WindowsInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.response.WindowsImageOptionResponse;
import com.example.serverprovision.provisioning.setting.enums.WindowsImagePresence;
import com.example.serverprovision.provisioning.setting.vo.RequiredBoardModel;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bmc.repository.BmcRepository;
import com.example.serverprovision.global.entity.LifecycleEntity;
import com.example.serverprovision.management.os.entity.ISO;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.repository.ISORepository;
import com.example.serverprovision.management.os.repository.OSEnvironmentRepository;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.management.os.repository.OSPackageGroupRepository;
import com.example.serverprovision.management.raidcard.enums.RaidChipFamily;
import com.example.serverprovision.management.raidcard.repository.RaidCardRepository;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.response.BiosTemplateOptionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.DeprecatedUsageResponse;
import com.example.serverprovision.provisioning.setting.dto.response.ExecutionWarningResponse;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.OSInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.OSSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RaidConfigurationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RHELInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.response.PartitionPresetResponse;
import com.example.serverprovision.provisioning.setting.dto.response.ReferenceNamesResponse;
import com.example.serverprovision.provisioning.setting.dto.response.ReferencedDefinitionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionGroupResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingDetailResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingOSOptionGroupResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingOSOptionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingRaidCardOptionGroupResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingRaidCardOptionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.setting.dto.response.TimezoneRegionResponse;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.example.serverprovision.provisioning.setting.enums.SizeUnit;
import com.example.serverprovision.provisioning.setting.exception.SettingNotFoundException;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import com.example.serverprovision.provisioning.setting.repository.SettingSpecifications;
import com.example.serverprovision.provisioning.setting.dto.request.SettingListQuery;
import com.example.serverprovision.global.web.list.Paging;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import com.example.serverprovision.provisioning.setting.service.reference.ProcessReferenceInspectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * guest 세팅 정의서 조회 — JPA 구현 (U2-3, InMemory 스텁 대체).
 * 폼 선택지는 management 실데이터를 직조회한다(biossetting FK 전환 선례의 주입 방식 — 조회 전용).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class JpaSettingQueryService implements SettingQueryService {

    /** 고르기 창 · 선택지도 목록과 같이 최근에 만든 정의서가 위에 온다(U9 CP7). */
    private static final Sort RECENT_FIRST = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));

    private final SettingDefinitionRepository repository;
    private final ProcessReferenceInspectors referenceInspectors;
    // U3-2-b — 정의서 삭제 경고용 역참조 카운트(SPI, 순환 회피 DEC-D). 구현은 assignment 도메인이 제공.
    private final AssignmentUsageInspector assignmentUsageInspector;
    private final BoardModelRepository boardModelRepository;
    private final BiosRepository biosRepository;
    private final BmcRepository bmcRepository;
    private final OSMetadataRepository osMetadataRepository;
    private final ISORepository isoRepository;
    private final OSEnvironmentRepository osEnvironmentRepository;
    private final OSPackageGroupRepository osPackageGroupRepository;
    private final BiosSettingTemplateRepository biosSettingTemplateRepository;
    // U4-1-1 — RAID 카드 선택지 · 상세의 카드명 해석. setting → management.raidcard 단방향(boards 선례).
    private final RaidCardRepository raidCardRepository;
    // E4-1-a-2 — Windows 설치 이미지 선택지 · 옵션 차단 판정 · 상세의 소스 대조. setting → execution.wininstall 단방향(RaidPlanner 선례).
    private final WindowsImageCatalog windowsImageCatalog;

    // E4-1-b-2 — OS 옵션 차단 사유의 SSOT(계열 검사기에 넘긴다). 1단 검사기(서버 가드)와 같은 빈이다.
    private final OsInstallTargetPolicy osInstallTargetPolicy;

    /** deprecatedAt(Instant) 의 화면 표기 — 프로젝트 표기 관례(KST yyyy-MM-dd HH:mm)를 따른다. */
    private static final DateTimeFormatter DEPRECATED_AT_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul"));

    private static String deprecatedAtDisplay(LifecycleEntity entity) {
        return entity.getDeprecatedAt() == null ? null : DEPRECATED_AT_FORMAT.format(entity.getDeprecatedAt());
    }

    @Override
    public Page<SettingSummaryResponse> search(SettingListQuery query, Pageable pageable) {
        // S8-1 — 조건은 Specification 한 벌, 정렬은 화이트리스트 enum 이 만든 Sort 로. 삭제분은 includeDeleted 일 때만(DEC-F).
        return repository
                .findAll(SettingSpecifications.of(query), Paging.of(pageable, query.sort(), query.dir()))
                .map(this::toSummary);
    }

    /**
     * 할당 가능한 정의서 선택지(U3-2-b DEC-G) — 게스트 서버 상세의 할당 · 재할당 드롭다운이 쓴다.
     *
     * <p>차단 판정은 도메인 SSOT {@code SettingDefinition.assignBlockReason()} 하나로, 서버 가드
     * ({@code AssignmentCommandService})와 같은 메서드다 — 옵션에서 뺀 정의서를 direct POST 로 밀어 넣으면
     * 같은 판정이 409 로 거절한다(드리프트 0). deprecated 는 차단 사유가 아니므로 목록에 남고, 응답의
     * {@code deprecated} 플래그로 옵션 라벨에 사용 중단 권고를 덧붙인다.</p>
     */
    @Override
    public List<SettingSummaryResponse> findAssignable() {
        return repository.findAllByIsDeletedFalse(RECENT_FIRST).stream()
                .filter(d -> d.assignBlockReason() == null)
                .map(this::toAssignableSummary)
                .toList();
    }

    /**
     * 조건으로 거른 할당 선택지(R20) — 목록 화면의 Specification 을 그대로 쓰고(이름 · 단계 · 생성 일시), 차단 판정은
     * {@link #findAssignable()} 과 같은 도메인 SSOT 다. 쪽 나눔은 쓰지 않고(모달은 한 번에 보여 준다) 최근에 만든 정의서가 위에 온다.
     */
    @Override
    public List<SettingSummaryResponse> findAssignable(SettingListQuery query) {
        return repository.findAll(SettingSpecifications.of(query), RECENT_FIRST).stream()
                .filter(d -> d.assignBlockReason() == null)
                .map(this::toAssignableSummary)
                .toList();
    }

    /**
     * 선택지 행 조립 — 목록 행에 <b>요구 메인보드</b>를 덧댄다(U3-5-a).
     *
     * <p>전체 목록({@code findAll})에는 싣지 않는다. 요구 보드는 "이 서버에 붙일 수 있는가" 를 따질 때만
     * 뜻이 있고, 그 판정을 하지 않는 화면에서는 보드명 조회가 순수한 낭비이기 때문이다.</p>
     */
    private SettingSummaryResponse toAssignableSummary(SettingDefinition definition) {
        RequiredBoardModel required = RequiredBoardModel.from(
                definition.getProcesses().stream().map(p -> p.getPayload().request()).toList(),
                boardModelId -> boardModelRepository.findById(boardModelId)
                        .map(BoardModel::getModelName)
                        .orElse("등록되지 않은 보드"));
        return new SettingSummaryResponse(
                definition.getId(), definition.getName(), sortedTypes(definition),
                definition.isDeleted(), definition.isEnabled(), definition.isDeprecated(),
                definition.getCreatedAt(),
                required != null ? required.id() : null,
                required != null ? required.name() : null);
    }

    @Override
    public SettingDetailResponse findDetail(Long id) {
        // soft-deleted 정의서도 상세로 접근 가능하다(DEC-F) — findById 로 전건 조회하고 deleted 플래그를 실어
        // "삭제됨" 배지 + 복원/영구삭제 액션을 렌더한다.
        SettingDefinition definition = repository.findById(id)
                .orElseThrow(() -> new SettingNotFoundException(id));
        return toDetail(definition);
    }

    /**
     * 여러 건의 상세를 한 트랜잭션에서 (U3-5-b) — 정의서 선택 모달이 우측 패널을 전부 미리 렌더한다.
     *
     * <p>없는 id 는 결과에서 빠진다. 호출자가 방금 받은 선택지에서 뽑은 id 를 넘기므로 빠졌다는 것은 그
     * 사이에 삭제됐다는 뜻이고, 그때 목록에서 빼는 것이 이미 정해진 규칙이다(U3-2-b DEC-G).</p>
     */
    @Override
    public List<SettingDetailResponse> findDetailsOf(List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return repository.findAllById(ids).stream().map(this::toDetail).toList();
    }

    /**
     * 소프트참조 해석 (U3-5-d) — soft-deleted 까지 포함해 전건에서 찾는다.
     *
     * <p>{@code findByIdAndIsDeletedFalse} 를 쓰지 않는 이유는 <b>"삭제됐다" 와 "아예 없다" 를 구분해
     * 알려야</b> 하기 때문이다. 둘 다 못 쓰는 것은 같지만 사용자가 할 일이 다르다 — 삭제된 것은 휴지통에서
     * 복원할 수 있고, 사라진 것은 표준을 다시 정하는 수밖에 없다. 사유 문자열은 삭제라면 도메인
     * {@code assignBlockReason()} 이, 부재라면 {@link ReferencedDefinitionResponse#gone} 이 만든다.</p>
     *
     * <p>요약을 {@code toAssignableSummary} 로 조립하는 것은 요구 메인보드가 필요해서다 — 이 참조를 받은
     * 화면이 곧바로 "표준을 붙이면 어느 멤버에 붙는가" 를 판정하는데, 그 판정의 입력이 요구 보드다.</p>
     */
    @Override
    public ReferencedDefinitionResponse resolveReference(Long definitionId) {
        return repository.findById(definitionId)
                .map(definition -> new ReferencedDefinitionResponse(
                        definition.getId(),
                        toAssignableSummary(definition),
                        definition.assignBlockReason()))
                .orElseGet(() -> ReferencedDefinitionResponse.gone(definitionId));
    }

    private SettingDetailResponse toDetail(SettingDefinition definition) {
        List<AbstractProcessRequest> processList =
                sortedProcesses(definition).stream().map(p -> p.getPayload().request()).toList();
        return new SettingDetailResponse(
                definition.getId(), definition.getName(),
                definition.isDeleted(), definition.isEnabled(), definition.isDeprecated(),
                // 삭제 확인 모달의 정보성 경고(DEC-C) — 활성 할당 수. 차단이 아니라 안내.
                assignmentUsageInspector.countReferencing(definition.getId()),
                processList,
                collectDeprecatedUsages(processList),
                collectExecutionWarnings(processList),
                resolveReferenceNames(processList),
                definition.getCreatedAt(), definition.getUpdatedAt());
    }

    /**
     * "실행 시 건너뜀 가능" 경고(사용자 확정 2026-07-06) — SPECIFIED 보드 + '최신 버전' 인데 그 보드의
     * enabled 펌웨어가 0개면 해당 축은 실행 시 해석 불가 → skip + PARTIAL_SUCCESS(Stage 4, Q2 선례).
     * 저장은 막지 않는다(정의서=재사용 템플릿 — 실행 전 펌웨어 등록 시 자동 해소). AUTO 는 감지 보드를
     * 설계 시점에 모르므로 판정 대상이 아니다.
     */
    private List<ExecutionWarningResponse> collectExecutionWarnings(List<AbstractProcessRequest> processList) {
        List<ExecutionWarningResponse> result = new ArrayList<>();
        for (AbstractProcessRequest process : processList) {
            if (!(process instanceof BasicUpdateRequest firmware) || firmware.getBoardModel().isAuto()) {
                continue;
            }
            Long boardId = firmware.getBoardModel().boardModelId();
            List<String> warnings = new ArrayList<>();
            if (firmware.getBios().isLatest()
                    && biosRepository.findAllByBoardModel_IdAndIsDeletedFalse(boardId).stream()
                            .noneMatch(LifecycleEntity::isEnabled)) {
                warnings.add("이 보드에 등록된 BIOS 펌웨어가 없어 실행 시 BIOS 업데이트를 생략합니다.");
            }
            if (firmware.getBmc().isLatest()
                    && bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(boardId).stream()
                            .noneMatch(LifecycleEntity::isEnabled)) {
                warnings.add("이 보드에 등록된 BMC 펌웨어가 없어 실행 시 BMC 업데이트를 생략합니다.");
            }
            if (!warnings.isEmpty()) {
                result.add(new ExecutionWarningResponse(process.processType(), List.copyOf(warnings), false));
            }
        }
        // ISO 소실/비활성 레이스(저장 시엔 유효했던 참조) — OS 설치는 건너뛸 수 없는 본체 단계라 blocking.
        for (AbstractProcessRequest process : processList) {
            if (process instanceof OSInstallationRequest install && install.getIsoId() != null) {
                boolean usable = isoRepository.findById(install.getIsoId())
                        .filter(iso -> !iso.isDeleted())
                        .filter(LifecycleEntity::isEnabled)
                        .isPresent();
                if (!usable) {
                    result.add(new ExecutionWarningResponse(process.processType(),
                            List.of("선택한 설치 이미지(ISO)가 삭제되었거나 비활성화되어 실행이 실패합니다."), true));
                }
            }
        }
        return List.copyOf(result);
    }

    /** IANA 대륙형 region — Etc/US 등 legacy alias 는 제외(설치기 UI 와 같은 목록). */
    private static final java.util.Set<String> TZ_REGIONS = java.util.Set.of(
            "Africa", "America", "Antarctica", "Arctic", "Asia",
            "Atlantic", "Australia", "Europe", "Indian", "Pacific");

    /** 타임존 선택지 — JVM 내장 IANA tzdb 를 대륙별로 그룹핑(사용자 확정 2026-07-12). */
    @Override
    public List<TimezoneRegionResponse> findTimezoneOptions() {
        Map<String, List<String>> byRegion = new java.util.TreeMap<>();
        for (String zoneId : java.time.ZoneId.getAvailableZoneIds()) {
            int slash = zoneId.indexOf('/');
            if (slash < 0) {
                continue;
            }
            String region = zoneId.substring(0, slash);
            if (!TZ_REGIONS.contains(region)) {
                continue;
            }
            byRegion.computeIfAbsent(region, k -> new ArrayList<>()).add(zoneId.substring(slash + 1));
        }
        return byRegion.entrySet().stream()
                .map(e -> new TimezoneRegionResponse(e.getKey(), e.getValue().stream().sorted().toList()))
                .toList();
    }

    /** 사용 가능한(비삭제·enabled) ISO — 옵션 제외 판정과 선택지 조립이 같은 식(단일 SSOT). */
    private List<ISO> availableIsos(OSMetadata os) {
        return os.getIsos().stream()
                .filter(iso -> !iso.isDeleted())
                .filter(LifecycleEntity::isEnabled)
                .toList();
    }

    /** ISO 표시명 — 경로의 파일명 세그먼트(버전 필드가 없어 파일명이 식별자). */
    private static String isoDisplayName(ISO iso) {
        String path = iso.getIsoPath();
        int idx = path == null ? -1 : path.lastIndexOf('/');
        return path == null ? "" : (idx >= 0 ? path.substring(idx + 1) : path);
    }

    /**
     * 참조 id → 표시명 해석(상세 렌더용, 사용자 지시). payload 스캔은 화면 계약 조립의 관심사라
     * 여기 두고, 이름 해석이 계열 축으로 갈라지기 시작하면 inspector SPI 로 승격을 검토한다(§8).
     */
    private ReferenceNamesResponse resolveReferenceNames(List<AbstractProcessRequest> processList) {
        Map<Long, String> boards = new LinkedHashMap<>();
        Map<Long, String> biosVersions = new LinkedHashMap<>();
        Map<Long, String> bmcVersions = new LinkedHashMap<>();
        Map<Long, String> osNames = new LinkedHashMap<>();
        Map<Long, String> environments = new LinkedHashMap<>();
        Map<Long, String> packageGroups = new LinkedHashMap<>();
        Map<Long, String> templates = new LinkedHashMap<>();
        Map<Long, String> isos = new LinkedHashMap<>();
        Map<Long, String> raidCards = new LinkedHashMap<>();
        Map<Long, RaidChipFamily> raidCardFamilies = new LinkedHashMap<>();
        Map<String, ReferenceNamesResponse.WindowsImageReference> windowsImages = new LinkedHashMap<>();
        for (AbstractProcessRequest process : processList) {
            if (process instanceof BasicSettingRequest basicSetting) {
                biosSettingTemplateRepository.findAllById(basicSetting.getBiosSettingTemplateIds())
                        .forEach(t -> templates.put(t.getId(), t.getName()));
                if (basicSetting.getBoardModel() != null && !basicSetting.getBoardModel().isAuto()) {
                    boardModelRepository.findById(basicSetting.getBoardModel().boardModelId())
                            .ifPresent(b -> boards.put(b.getId(), b.getModelName()));
                }
            } else if (process instanceof BasicUpdateRequest firmware && !firmware.getBoardModel().isAuto()) {
                boardModelRepository.findById(firmware.getBoardModel().boardModelId())
                        .ifPresent(b -> boards.put(b.getId(), b.getModelName()));
                if (!firmware.getBios().isLatest()) {
                    biosRepository.findById(firmware.getBios().firmwareId())
                            .ifPresent(b -> biosVersions.put(b.getId(), b.getVersion()));
                }
                if (!firmware.getBmc().isLatest()) {
                    bmcRepository.findById(firmware.getBmc().firmwareId())
                            .ifPresent(b -> bmcVersions.put(b.getId(), b.getVersion()));
                }
            } else if (process instanceof OSInstallationRequest install) {
                osMetadataRepository.findById(install.getOsMetadataId())
                        .ifPresent(os -> osNames.put(os.getId(),
                                os.getOsName().getDisplayName() + " " + os.getOsVersion()));
                if (install.getIsoId() != null) {
                    isoRepository.findById(install.getIsoId())
                            .ifPresent(iso -> isos.put(iso.getId(), isoDisplayName(iso)));
                }
                if (install instanceof RHELInstallationRequest rhel) {
                    osEnvironmentRepository.findById(rhel.getEnvironmentId())
                            .ifPresent(e -> environments.put(e.getId(), e.getDisplayName()));
                    osPackageGroupRepository.findAllById(rhel.getPackageGroupIds())
                            .forEach(g -> packageGroups.put(g.getId(), g.getDisplayName()));
                }
                if (install instanceof WindowsInstallationRequest windows && windows.getImageName() != null) {
                    // 조회 시점 대조(E4-1-a-2 D-10) — 운영 절차가 소스를 바꿔도 정의서는 모르므로 여기서 드러낸다.
                    InstallSourceSnapshot snapshot = windowsImageCatalog.snapshot();
                    windowsImages.put(windows.getImageName().value(), new ReferenceNamesResponse.WindowsImageReference(
                            snapshot.find(windows.getImageName()).map(image -> image.displayName())
                                    .orElse(windows.getImageName().value()),
                            WindowsImagePresence.judge(snapshot, windows.getImageName())));
                }
            } else if (process instanceof RaidConfigurationRequest raid && raid.getRaidCardId() != null) {
                // 소프트참조(U4-1-1) — 삭제된 카드는 맵에 넣지 않아 템플릿이 "(사라진 카드 #id)" 로 그린다.
                raidCardRepository.findByIdAndIsDeletedFalse(raid.getRaidCardId())
                        .ifPresent(card -> {
                            raidCards.put(card.getId(), card.displayName());
                            raidCardFamilies.put(card.getId(), card.getChipFamily());
                        });
            } else if (process instanceof OSSettingRequest setting) {
                osMetadataRepository.findById(setting.getOsMetadataId())
                        .ifPresent(os -> osNames.put(os.getId(),
                                os.getOsName().getDisplayName() + " " + os.getOsVersion()));
            }
        }
        return new ReferenceNamesResponse(
                Map.copyOf(boards), Map.copyOf(biosVersions), Map.copyOf(bmcVersions),
                Map.copyOf(osNames), Map.copyOf(environments), Map.copyOf(packageGroups),
                Map.copyOf(templates), Map.copyOf(isos), Map.copyOf(raidCards), Map.copyOf(windowsImages),
                Map.copyOf(raidCardFamilies));
    }

    /** 설치 소스의 이미지 목록 그대로(E4-1-a-2) — 준비되지 않았으면 빈 목록(옵션 차단은 installBlockReason 이 맡는다). */
    @Override
    public List<WindowsImageOptionResponse> findWindowsImageOptions() {
        return windowsImageCatalog.snapshot().images().stream()
                .map(image -> new WindowsImageOptionResponse(image.name().value(), image.displayName(),
                        image.installationType(), image.editionId(), image.index()))
                .toList();
    }

    /**
     * 단계별 deprecated 자원 사용 판정(조회 시점 — 상세 카드의 작은 표시). 타입별 서술은
     * {@code ProcessReferenceInspector} dispatch (U2-3-1 — Command 가드와 같은 검사기가
     * 서술도 담당해 참조 지식의 SSOT 가 하나다).
     */
    private List<DeprecatedUsageResponse> collectDeprecatedUsages(List<AbstractProcessRequest> processList) {
        return processList.stream()
                .map(p -> new DeprecatedUsageResponse(
                        p.processType(),
                        List.copyOf(referenceInspectors.inspectorFor(p.processType()).describeDeprecatedReferences(p))))
                .filter(u -> !u.resourceNames().isEmpty())
                .toList();
    }

    /** 제조사(Vendor) 그룹 — repository 의 vendor asc 정렬을 그대로 승계한다(LinkedHashMap). */
    @Override
    public List<SettingBoardOptionGroupResponse> findBoardOptions() {
        Map<String, List<SettingBoardOptionResponse>> groups = new LinkedHashMap<>();
        // disabled(effective) 자원은 렌더 배제(사용자 지시) — 상태 분기는 Service 레이어 관례(repository 주석 SSOT).
        boardModelRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc().stream()
                .filter(LifecycleEntity::isEnabled)
                .forEach(board ->
                groups.computeIfAbsent(board.getVendor().getDisplayName(), k -> new ArrayList<>())
                        .add(new SettingBoardOptionResponse(
                                board.getId(),
                                board.getModelName(),
                                board.isDeprecated(),
                                deprecatedAtDisplay(board),
                                board.getDescription(),
                                biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(board.getId()).stream()
                                        .filter(LifecycleEntity::isEnabled)
                                        .map(b -> new SettingBoardOptionResponse.FirmwareOption(
                                                b.getId(), b.getVersion(), b.isDeprecated(), deprecatedAtDisplay(b), b.getDescription()))
                                        .toList(),
                                bmcRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(board.getId()).stream()
                                        .filter(LifecycleEntity::isEnabled)
                                        .map(b -> new SettingBoardOptionResponse.FirmwareOption(
                                                b.getId(), b.getVersion(), b.isDeprecated(), deprecatedAtDisplay(b), b.getDescription()))
                                        .toList())));
        return groups.entrySet().stream()
                .map(e -> new SettingBoardOptionGroupResponse(e.getKey(), List.copyOf(e.getValue())))
                .toList();
    }

    /** BASIC_SETTING 단계 폼의 BIOS 세팅 템플릿 선택지 — 보드 연동 필터용 보드 정보 포함(U2-2-3). */
    public List<BiosTemplateOptionResponse> findBiosTemplateOptions() {
        return biosSettingTemplateRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(BiosTemplateOptionResponse::from)
                .toList();
    }

    /**
     * OS 설치 단계 폼의 RAID 카드 선택지(U4-1-1) — 제조사 그룹, repository 의 vendor asc 정렬 승계.
     * disabled(effective) 는 렌더 배제 · deprecated 는 포함 + 메타({@link #findBoardOptions} 와 같은 lifecycle 규칙).
     */
    @Override
    public List<SettingRaidCardOptionGroupResponse> findRaidCardOptions() {
        Map<String, List<SettingRaidCardOptionResponse>> groups = new LinkedHashMap<>();
        raidCardRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc().stream()
                .filter(LifecycleEntity::isEnabled)
                .forEach(card -> groups.computeIfAbsent(card.getVendor().getDisplayName(), k -> new ArrayList<>())
                        .add(SettingRaidCardOptionResponse.of(card, deprecatedAtDisplay(card))));
        return groups.entrySet().stream()
                .map(e -> new SettingRaidCardOptionGroupResponse(e.getKey(), List.copyOf(e.getValue())))
                .toList();
    }

    /** OS 상수(배포판과 메이저, S23-1) 그룹. "Rocky Linux 9" 의 버전들이 한 그룹에 묶인다. osName asc 정렬 승계. */
    @Override
    public List<SettingOSOptionGroupResponse> findOSOptions() {
        Map<String, List<SettingOSOptionResponse>> groups = new LinkedHashMap<>();
        osMetadataRepository.findAllByIsDeletedFalseOrderByOsNameAscCreatedAtDesc().stream()
                .sorted(OSMetadata.CATALOG_ORDER)   // S23-1 — 묶음 순서는 OS 상수 선언 순서
                .filter(LifecycleEntity::isEnabled)
                // R11 — Windows 계열도 옵션에 실린다(식별 전용 기록의 대상). 리눅스 계열은 실리되
                // plannedBlockReason 으로 disabled 표시된다(제외가 아니라 차단 + 사유 — UI 1차 차단 원칙).
                // 사용 가능한 ISO 가 없는 OS 는 선택 자체가 불가(사용자 확정 2026-07-11) — 옵션에서 제외.
                .filter(os -> !availableIsos(os).isEmpty())
                .forEach(os -> groups.computeIfAbsent(os.getOsName().label(), k -> new ArrayList<>())
                        .add(toOSOption(os)));
        return groups.entrySet().stream()
                .map(e -> new SettingOSOptionGroupResponse(e.getKey(), List.copyOf(e.getValue())))
                .toList();
    }

    @Override
    public List<PartitionPresetResponse> findDefaultPartitions(String osName) {
        // 계열 무관 표준 프리셋 — 분기하지 않기로 확정(사용자 2026-07-11: /boot·/ 는 ext4 고정).
        return List.of(
                new PartitionPresetResponse("/boot/efi", FileSystem.EFI, 1L, SizeUnit.GB, false),
                new PartitionPresetResponse("/boot", FileSystem.EXT4, 1L, SizeUnit.GB, false),
                new PartitionPresetResponse("swap", FileSystem.SWAP, 16L, SizeUnit.GB, false),
                new PartitionPresetResponse("/", FileSystem.EXT4, null, null, true));
    }

    /* ─────────────────────────── 내부 조립 ─────────────────────────── */

    /** 목록 행 조립 — 전체 목록(findAll)과 할당 선택지(findAssignable)가 같은 표현을 공유한다. */
    private SettingSummaryResponse toSummary(SettingDefinition definition) {
        return new SettingSummaryResponse(
                definition.getId(), definition.getName(), sortedTypes(definition),
                definition.isDeleted(), definition.isEnabled(), definition.isDeprecated(),
                definition.getCreatedAt());
    }

    // D7 — 순서 컬럼 없음: 재조립·표시 순서는 SettingProcessType enum 선언 순(= 실행 의미 순서)으로 결정적.
    private List<SettingProcess> sortedProcesses(SettingDefinition definition) {
        return definition.getProcesses().stream()
                .sorted(Comparator.comparing(SettingProcess::getProcessType))
                .toList();
    }

    private List<com.example.serverprovision.provisioning.setting.enums.SettingProcessType> sortedTypes(SettingDefinition definition) {
        return sortedProcesses(definition).stream().map(SettingProcess::getProcessType).toList();
    }

    private SettingOSOptionResponse toOSOption(OSMetadata os) {
        // 차단 사유의 SSOT = OsInstallTargetPolicy — 1단 검사기(서버 가드)와 같은 판정(E4-1-b-2 D-1).
        return new SettingOSOptionResponse(
                os.getId(),
                os.getOsName().name(),
                os.getOsName().getDisplayName(),
                os.getOsVersion(),
                OSFamily.of(os.getOsName()),
                osInstallTargetPolicy.blockReason(os),
                os.rhelRelease().map(r -> r.supportsRootSshFlag()).orElse(false),
                os.isDeprecated(),
                deprecatedAtDisplay(os),
                os.getDescription(),
                availableIsos(os).stream().map(this::toIsoOption).toList());
    }

    /**
     * ISO 선택지 + 그 ISO 가 제공하는 환경/패키지 그룹(사용자 확정 2026-07-11 — comps.xml 은
     * ISO 스코프). 환경의 groupIds 는 "환경 허용 그룹 ∩ ISO 제공 그룹" — UI·서버 가드가 같은 식.
     */
    private SettingOSOptionResponse.IsoOption toIsoOption(ISO iso) {
        var providedGroupIds = iso.getProvidedPackageGroups().stream()
                .map(com.example.serverprovision.management.os.entity.OSPackageGroup::getId)
                .collect(java.util.stream.Collectors.toSet());
        return new SettingOSOptionResponse.IsoOption(
                iso.getId(), isoDisplayName(iso), iso.getIsoPath(), iso.isDeprecated(), deprecatedAtDisplay(iso),
                iso.getDescription(),
                iso.getCreatedAt() == null ? null : DEPRECATED_AT_FORMAT.format(iso.getCreatedAt().atZone(ZoneId.systemDefault())),
                iso.getLastIntegrityStatus() != null ? iso.getLastIntegrityStatus() : com.example.serverprovision.global.marker.IntegrityStatus.NOT_VERIFIED,
                iso.getProvidedEnvironments().stream()
                        .map(e -> new SettingOSOptionResponse.EnvironmentOption(
                                e.getId(), e.getDisplayName(),
                                e.getGroups().stream()
                                        .map(com.example.serverprovision.management.os.entity.OSPackageGroup::getId)
                                        .filter(providedGroupIds::contains)
                                        .toList(),
                                e.isDefault()))
                        .toList(),
                iso.getProvidedPackageGroups().stream()
                        .map(g -> new SettingOSOptionResponse.Option(g.getId(), g.getDisplayName()))
                        .toList(),
                iso.installSelectionBlockReason(),   // E4-1-b-2 D-20 — 1단 검사기와 같은 도메인 메서드
                iso.getRegistrationFailure());
    }
}
