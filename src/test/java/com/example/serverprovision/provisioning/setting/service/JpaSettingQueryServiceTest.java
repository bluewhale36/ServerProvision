package com.example.serverprovision.provisioning.setting.service;

import com.example.serverprovision.provisioning.setting.service.reference.os.OsInstallTargetPolicy;
import com.example.serverprovision.execution.wininstall.catalog.InstallSourceSnapshot;
import com.example.serverprovision.execution.wininstall.catalog.WindowsImageCatalog;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bmc.entity.BoardBMC;
import com.example.serverprovision.management.bmc.repository.BmcRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.management.os.repository.OSEnvironmentRepository;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.management.os.repository.OSPackageGroupRepository;
import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.FirmwareSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionGroupResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingDetailResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingOSOptionGroupResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingOSOptionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.example.serverprovision.provisioning.setting.dto.response.ExecutionWarningResponse;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.example.serverprovision.provisioning.setting.exception.SettingNotFoundException;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import com.example.serverprovision.provisioning.setting.dto.request.SettingListQuery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import com.example.serverprovision.provisioning.setting.vo.ProcessPayload;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * U2-3 CP4 — 조회 서비스 단위: enum 선언 순 재조립(D7)·선택지 실데이터 매핑(D5)·계열 필터.
 */
@ExtendWith(MockitoExtension.class)
class JpaSettingQueryServiceTest {

    @Mock SettingDefinitionRepository repository;
    @Mock com.example.serverprovision.provisioning.setting.service.reference.ProcessReferenceInspectors referenceInspectors;
    @Mock com.example.serverprovision.provisioning.setting.service.reference.ProcessReferenceInspector inspector;
    @Mock com.example.serverprovision.provisioning.setting.service.AssignmentUsageInspector assignmentUsageInspector;
    @Mock BoardModelRepository boardModelRepository;
    @Mock BiosRepository biosRepository;
    @Mock BmcRepository bmcRepository;
    @Mock OSMetadataRepository osMetadataRepository;
    @Mock OSEnvironmentRepository osEnvironmentRepository;
    @Mock OSPackageGroupRepository osPackageGroupRepository;
    @Mock com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository biosSettingTemplateRepository;
    @Mock com.example.serverprovision.management.raidcard.repository.RaidCardRepository raidCardRepository;
    @Mock com.example.serverprovision.management.os.repository.ISORepository isoRepository;
    @Mock WindowsImageCatalog windowsImageCatalog;
    @Mock OsInstallTargetPolicy osInstallTargetPolicy;   // E4-1-b-2 — 옵션 차단 사유는 계열 검사기로 가는 정책 빈
    @Mock FirmwareStepWarnings firmwareStepWarnings;   // 기본 mock 은 빈 목록이라 펌웨어 쪽 경고가 없다
    // 판정은 실제 정책으로 지난다. 화면이 받는 막힌 사유가 정책의 문장과 같은지 본다.
    @org.mockito.Spy com.example.serverprovision.provisioning.setting.service.reference.BoardSelectionPolicy boardSelectionPolicy =
            new com.example.serverprovision.provisioning.setting.service.reference.BoardSelectionPolicy();
    @Mock InstallIsoPolicy installIsoPolicy;   // HF72 — 설치 ISO 를 쓸 수 있는지. 개시 가드와 같은 판정
    @InjectMocks JpaSettingQueryService service;

    /** 저장 순서를 선언 순의 역(BASIC_SETTING → BASIC_UPDATE)으로 구성 — 재조립이 정렬함을 검증한다. */
    private SettingDefinition reversedDefinition() {
        return SettingDefinition.builder()
                .name("표준 세팅")
                .processes(List.of(
                        new SettingProcess(new ProcessPayload(new BasicSettingRequest(List.of()))),
                        new SettingProcess(new ProcessPayload(new BasicUpdateRequest(
                                new BoardModelSelectionRequest(BoardModelSelectionMode.AUTO, null),
                                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null),
                                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null))))))
                .build();
    }

    @Test
    @DisplayName("search — Specification · 화이트리스트 정렬로 한 쪽을 읽고 단계 타입 요약이 enum 선언 순(D7 · S8-1)")
    void search_summarizesTypesInEnumOrder() {
        given(repository.findAll(any(Specification.class), any(PageRequest.class)))
                .willReturn(new PageImpl<>(List.of(reversedDefinition())));

        Page<SettingSummaryResponse> result = service.search(defaultQuery(), PageRequest.of(0, 20));

        assertThat(result.getContent().get(0).processTypes())
                .containsExactly(SettingProcessType.BASIC_UPDATE, SettingProcessType.BASIC_SETTING);
        assertThat(result.getContent().get(0).deleted()).isFalse();
    }

    @Test
    @DisplayName("search — 삭제된 정의서는 삭제 플래그를 실어 보낸다(삭제 포함 목록의 배지 재료)")
    void search_carriesDeletedFlag() {
        SettingDefinition deleted = reversedDefinition();
        deleted.softDelete();
        given(repository.findAll(any(Specification.class), any(PageRequest.class)))
                .willReturn(new PageImpl<>(List.of(deleted)));

        Page<SettingSummaryResponse> result = service.search(defaultQuery(), PageRequest.of(0, 20));

        assertThat(result.getContent().get(0).deleted()).isTrue();
    }

    private SettingListQuery defaultQuery() {
        return new SettingListQuery(null, null, null, null, null, null, null, null, null);
    }

    @Test
    @DisplayName("findDetail — payload 재조립도 enum 선언 순 + deleted/referencingCount 적재 + 없는 id 404")
    void findDetail_reassemblesInEnumOrder() {
        // deprecated 서술은 검사기 위임(U2-3-1) — 이 테스트의 관심사가 아니므로 빈 서술로 스텁.
        given(referenceInspectors.inspectorFor(org.mockito.ArgumentMatchers.any())).willReturn(inspector);
        given(inspector.describeDeprecatedReferences(org.mockito.ArgumentMatchers.any())).willReturn(List.of());
        given(repository.findById(1L)).willReturn(Optional.of(reversedDefinition()));
        // U3-2-b — 삭제 경고용 활성 할당 수(SPI). 상세 응답에 실린다.
        // 인자를 고정하지 않는 이유 : 조회한 엔티티의 id 로 묻는데(U3-5-b 에서 여러 건 조회와 조립을 한
        // 메서드로 합치면서 그렇게 됐다), 엔티티 빌더는 id 를 받지 않는다(IDENTITY 생성). 실제 흐름에서는
        // findById(1L) 이 돌려준 것이므로 1L 과 같지만, 픽스처에서는 null 이다.
        given(assignmentUsageInspector.countReferencing(org.mockito.ArgumentMatchers.any()))
                .willReturn(2L);

        SettingDetailResponse detail = service.findDetail(1L);

        assertThat(detail.processList().get(0)).isInstanceOf(BasicUpdateRequest.class);
        assertThat(detail.processList().get(1)).isInstanceOf(BasicSettingRequest.class);
        assertThat(detail.deleted()).isFalse();
        // U3-2-b DEC-G — 활성/사용중단 축도 상세 응답에 실린다(배지 · 토글 버튼 라벨 SSOT).
        assertThat(detail.enabled()).isTrue();
        assertThat(detail.deprecated()).isFalse();
        assertThat(detail.referencingCount()).isEqualTo(2L);

        given(repository.findById(99L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.findDetail(99L)).isInstanceOf(SettingNotFoundException.class);
    }

    @Test
    @DisplayName("HF72 findDetail: 설치 ISO 를 쓸 수 없으면 개시할 수 없다고 경고하고, 쓸 수 있으면 경고가 없다")
    void findDetail_warnsWhenInstallIsoIsUnusable() {
        given(referenceInspectors.inspectorFor(any())).willReturn(inspector);
        given(inspector.describeDeprecatedReferences(any())).willReturn(List.of());
        var install = new com.example.serverprovision.provisioning.setting.dto.request.UbuntuInstallationRequest(4L, 40L,
                new com.example.serverprovision.provisioning.setting.dto.request.TimezoneRequest("Asia/Seoul", false),
                List.of(), List.of(), "ubuntu-node-01", true, true);
        given(repository.findById(1L)).willReturn(Optional.of(SettingDefinition.builder().name("설치")
                .processes(List.of(new SettingProcess(new ProcessPayload(install)))).build()));

        assertThat(service.findDetail(1L).executionWarnings()).isEmpty();

        given(installIsoPolicy.blockOf(any(), any())).willReturn(Optional.of(
                new com.example.serverprovision.execution.engine.osinstall.InstallResolution.Blocked<>(
                        com.example.serverprovision.execution.engine.osinstall.InstallBlockReason.ISO_DISABLED, "rocky.iso")));

        assertThat(service.findDetail(1L).executionWarnings()).singleElement().satisfies(warning -> {
            assertThat(warning.blocking()).isTrue();
            assertThat(warning.warnings()).containsExactly(
                    "선택한 설치 ISO 가 삭제되었거나 비활성 상태라 이 정의서로는 프로비저닝을 개시할 수 없습니다.");
        });
    }

    /**
     * U3-5-b — 정의서 선택 모달이 우측 패널을 전부 미리 그리므로 여러 건의 상세를 한 번에 받는다.
     *
     * <p>없는 id 에 예외를 던지지 않는 것이 {@code findDetail} 과 다른 점이다. 호출자가 방금 받은 선택지에서
     * 뽑은 id 를 넘기므로 빠졌다는 것은 그 사이에 삭제됐다는 뜻이고, 그때 목록에서 빼는 것이 이미 정해진
     * 규칙이다(U3-2-b DEC-G). 사용자가 지정한 id 를 확인하는 자리가 아니라 화면 재료를 모으는 자리다.</p>
     */
    @Test
    @DisplayName("findDetailsOf — 여러 건을 한 번에 · 없는 id 는 예외 대신 결과에서 빠진다 (U3-5-b)")
    void findDetailsOf_returnsFoundOnly() {
        given(referenceInspectors.inspectorFor(org.mockito.ArgumentMatchers.any())).willReturn(inspector);
        given(inspector.describeDeprecatedReferences(org.mockito.ArgumentMatchers.any())).willReturn(List.of());
        given(assignmentUsageInspector.countReferencing(org.mockito.ArgumentMatchers.any())).willReturn(0L);
        // 2 번은 그 사이에 삭제됐다 — 리포지토리가 1 건만 돌려준다
        given(repository.findAllById(List.of(1L, 2L))).willReturn(List.of(reversedDefinition()));

        List<SettingDetailResponse> details = service.findDetailsOf(List.of(1L, 2L));

        assertThat(details).hasSize(1);
        // 상세 조립은 findDetail 과 같은 경로를 탄다 — 단계 정렬(enum 선언 순)이 여기서도 살아 있어야
        // 모달 우측 패널과 상세 화면이 같은 순서로 보인다
        assertThat(details.get(0).processList().get(0)).isInstanceOf(BasicUpdateRequest.class);
        assertThat(details.get(0).processList().get(1)).isInstanceOf(BasicSettingRequest.class);
    }

    @Test
    @DisplayName("findDetailsOf — 빈 id 목록이면 리포지토리를 부르지 않는다")
    void findDetailsOf_emptyIdsShortCircuits() {
        assertThat(service.findDetailsOf(List.of())).isEmpty();
        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never())
                .findAllById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("findAssignable — 비활성 정의서는 선택지에서 제외 · deprecated 는 플래그와 함께 포함(DEC-G SSOT)")
    void findAssignable_excludesDisabled_keepsDeprecated() {
        SettingDefinition assignable = reversedDefinition();
        SettingDefinition deprecated = reversedDefinition();
        deprecated.deprecate();
        SettingDefinition disabled = reversedDefinition();
        disabled.toggleEnabled();
        org.springframework.data.domain.Sort recentFirst = org.springframework.data.domain.Sort
                .by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt")
                .and(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "id"));
        given(repository.findAllByIsDeletedFalse(recentFirst))   // U9 CP7 — 최근에 만든 정의서가 위
                .willReturn(List.of(assignable, deprecated, disabled));

        List<SettingSummaryResponse> options = service.findAssignable();

        // 제외 판정은 서버 가드와 같은 도메인 메서드(assignBlockReason) — 비활성만 빠진다.
        assertThat(options).hasSize(2);
        assertThat(options).extracting(SettingSummaryResponse::enabled).containsOnly(true);
        assertThat(options).extracting(SettingSummaryResponse::deprecated).containsExactly(false, true);
    }

    @Test
    @DisplayName("R20 · findAssignable(query) — 목록과 같은 Specification 으로 조회하고, 같은 차단 판정으로 비활성을 뺀다")
    @SuppressWarnings("unchecked")
    void findAssignable_withListQuery_reusesSpecificationAndBlockRule() {
        SettingDefinition assignable = reversedDefinition();
        SettingDefinition disabled = reversedDefinition();
        disabled.toggleEnabled();
        given(repository.findAll(org.mockito.ArgumentMatchers.<org.springframework.data.jpa.domain.Specification<SettingDefinition>>any(),
                org.mockito.ArgumentMatchers.any(org.springframework.data.domain.Sort.class)))
                .willReturn(List.of(assignable, disabled));

        List<SettingSummaryResponse> options = service.findAssignable(
                new com.example.serverprovision.provisioning.setting.dto.request.SettingListQuery(
                        "raid", null, null, null, false, null, null, null, null));

        assertThat(options).hasSize(1);
        assertThat(options).extracting(SettingSummaryResponse::enabled).containsOnly(true);
        org.mockito.Mockito.verify(repository).findAll(
                org.mockito.ArgumentMatchers.<org.springframework.data.jpa.domain.Specification<SettingDefinition>>any(),
                org.mockito.ArgumentMatchers.eq(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt")
                        .and(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "id"))));
    }

    /* ═══════════ 소프트참조 해석 (U3-5-d) ═══════════ */

    @Test
    @DisplayName("resolveReference — 쓸 수 있는 정의서는 사유 없이 요약과 함께 온다")
    void resolveReference_usableDefinition() {
        given(repository.findById(1L)).willReturn(Optional.of(reversedDefinition()));

        var reference = service.resolveReference(1L);

        assertThat(reference.resolved()).isTrue();
        assertThat(reference.usable()).isTrue();
        assertThat(reference.blockReason()).isNull();
        assertThat(reference.name()).isEqualTo("표준 세팅");
    }

    @Test
    @DisplayName("resolveReference — 비활성이면 사유가 도메인 SSOT(assignBlockReason) 에서 그대로 온다")
    void resolveReference_disabledCarriesDomainReason() {
        SettingDefinition disabled = reversedDefinition();
        disabled.toggleEnabled();
        given(repository.findById(1L)).willReturn(Optional.of(disabled));

        var reference = service.resolveReference(1L);

        assertThat(reference.resolved()).isTrue();
        assertThat(reference.usable()).isFalse();
        // findAssignable 이 목록에서 빼는 판정 · 서버 가드가 거절하는 판정과 같은 메서드다
        assertThat(reference.blockReason()).isEqualTo(disabled.assignBlockReason());
    }

    @Test
    @DisplayName("resolveReference — soft-deleted 도 찾아온다. '삭제됨' 과 '아예 없음' 은 할 일이 다르다")
    void resolveReference_findsSoftDeletedToTellItApart() {
        SettingDefinition deleted = reversedDefinition();
        deleted.softDelete();
        given(repository.findById(1L)).willReturn(Optional.of(deleted));

        var reference = service.resolveReference(1L);

        // 찾아온다 — 휴지통에서 복원할 수 있는 상태라 사용자가 할 일이 있다
        assertThat(reference.resolved()).isTrue();
        assertThat(reference.usable()).isFalse();
        assertThat(reference.blockReason()).contains("삭제");
    }

    @Test
    @DisplayName("resolveReference — 없으면 예외가 아니라 '사라짐' 이다. 소프트참조라 정상 상태다")
    void resolveReference_missingIsAValueNotAnException() {
        given(repository.findById(9L)).willReturn(Optional.empty());

        var reference = service.resolveReference(9L);

        assertThat(reference.resolved()).isFalse();
        assertThat(reference.usable()).isFalse();
        assertThat(reference.definitionId()).isEqualTo(9L);
        // 빈칸으로 두면 화면이 무엇을 해제하려는지 적을 수 없다
        assertThat(reference.name()).contains("9");
    }

    @Test
    @DisplayName("findDetail: 펌웨어 업데이트와 BIOS 설정의 경고는 FirmwareStepWarnings 가 낸 것을 그대로 싣는다")
    void findDetail_carriesFirmwareStepWarnings() {
        given(referenceInspectors.inspectorFor(org.mockito.ArgumentMatchers.any())).willReturn(inspector);
        given(inspector.describeDeprecatedReferences(org.mockito.ArgumentMatchers.any())).willReturn(List.of());
        // 인자 미고정 사유는 위 findDetail 테스트의 주석 참고(픽스처 엔티티는 id 를 갖지 못한다).
        given(assignmentUsageInspector.countReferencing(org.mockito.ArgumentMatchers.any()))
                .willReturn(0L);
        SettingDefinition definition = SettingDefinition.builder()
                .name("경고 세팅")
                .processes(List.of(new SettingProcess(new ProcessPayload(new BasicUpdateRequest(
                        BoardModelSelectionRequest.specified(6L),
                        new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null),
                        new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null))))))
                .build();
        given(repository.findById(1L)).willReturn(Optional.of(definition));
        ExecutionWarningResponse fromFirmware = new ExecutionWarningResponse(
                SettingProcessType.BASIC_UPDATE, List.of("이 보드에 승인된 BIOS 펌웨어가 없어 실행 시 BIOS 업데이트를 생략합니다."), false);
        given(firmwareStepWarnings.of(org.mockito.ArgumentMatchers.anyList())).willReturn(List.of(fromFirmware));

        SettingDetailResponse detail = service.findDetail(1L);

        assertThat(detail.executionWarnings()).containsExactly(fromFirmware);
    }
    @Test
    @DisplayName("findBoardOptions — BoardModel 실데이터 + 보드별 BIOS/BMC 버전 목록 (D5)")
    void findBoardOptions_mapsManagementData() {
        BoardModel board = Mockito.mock(BoardModel.class);
        given(board.getId()).willReturn(6L);
        given(board.getModelName()).willReturn("MS73-HB1");
        given(board.getVendor()).willReturn(com.example.serverprovision.management.board.enums.Vendor.GIGABYTE);
        given(board.isEnabled()).willReturn(true);
        given(board.isDeprecated()).willReturn(true); // deprecated 메타 전달 검증 겸용
        given(board.getDeprecatedAt()).willReturn(java.time.Instant.parse("2026-07-01T03:00:00Z"));
        given(board.getSupport()).willReturn(com.example.serverprovision.management.board.vo.BoardSupport.initial());
        given(boardModelRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc())
                .willReturn(List.of(board));
        BoardBIOS bios = Mockito.mock(BoardBIOS.class);
        given(bios.getId()).willReturn(1L);
        given(bios.getVersion()).willReturn("F10");
        given(bios.isUsable()).willReturn(true);   // 활성이고 승인된 펌웨어만 선택지다
        given(bios.isDeprecated()).willReturn(false);
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(6L))
                .willReturn(List.of(bios));
        BoardBMC bmc = Mockito.mock(BoardBMC.class);
        given(bmc.getId()).willReturn(2L);
        given(bmc.getVersion()).willReturn("12.61.09");
        given(bmc.isEnabled()).willReturn(true);
        given(bmc.isDeprecated()).willReturn(false);
        given(bmcRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(6L))
                .willReturn(List.of(bmc));

        List<SettingBoardOptionGroupResponse> groups = service.findBoardOptions();

        // 제조사 optgroup 1개(Gigabyte) 아래에 보드가 묶인다.
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).vendor()).isEqualTo("Gigabyte");
        assertThat(groups.get(0).boards().get(0).name()).isEqualTo("MS73-HB1");
        assertThat(groups.get(0).boards().get(0).biosList()).containsExactly(
                new SettingBoardOptionResponse.FirmwareOption(1L, "F10", false, null, null));
        assertThat(groups.get(0).boards().get(0).bmcList()).containsExactly(
                new SettingBoardOptionResponse.FirmwareOption(2L, "12.61.09", false, null, null));
        // deprecated 메타 — 화면 modal/뱃지의 데이터 소스 (KST 표기).
        assertThat(groups.get(0).boards().get(0).deprecated()).isTrue();
        assertThat(groups.get(0).boards().get(0).deprecatedAtDisplay()).isEqualTo("2026-07-01 12:00");
        // 활성 메인보드는 고를 수 있고, 지원 상태 표기는 메인보드 모델 관리와 같은 출처에서 온다.
        assertThat(groups.get(0).boards().get(0).enabled()).isTrue();
        assertThat(groups.get(0).boards().get(0).selectable()).isTrue();
        assertThat(groups.get(0).boards().get(0).supportLabel()).isEqualTo("미검증");
    }

    @Test
    @DisplayName("findBoardOptions: 비활성 메인보드는 후보에 들되 막힌 사유를 싣고, 쓸 수 없는 BIOS 펌웨어(비활성, 미검증)는 뺀다")
    void findBoardOptions_keepsDisabledBoardBlocked_andExcludesUnusableBios() {
        BoardModel disabledBoard = boardOf(10L, "MD72-HB3", false);
        BoardModel enabledBoard = boardOf(6L, "MS73-HB1", true);
        given(boardModelRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc())
                .willReturn(List.of(disabledBoard, enabledBoard));
        // 실제 엔티티로 판정을 지나게 한다: 비활성인 승인 펌웨어와 활성인 미검증 펌웨어 모두 굽기 목표가 아니다.
        BoardBIOS disabledApproved = BoardBIOS.builder().id(1L).name("b1").version("F31").isEnabled(false).isDeleted(false).build();
        disabledApproved.approve("root", java.time.LocalDateTime.of(2026, 11, 30, 10, 0));
        BoardBIOS enabledUnverified = BoardBIOS.builder().id(2L).name("b2").version("F32").isEnabled(true).isDeleted(false).build();
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(6L))
                .willReturn(List.of(disabledApproved, enabledUnverified));
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(10L)).willReturn(List.of());

        List<SettingBoardOptionGroupResponse> groups = service.findBoardOptions();

        assertThat(groups).hasSize(1);
        List<SettingBoardOptionResponse> boards = groups.get(0).boards();
        assertThat(boards).extracting(SettingBoardOptionResponse::name).containsExactly("MD72-HB3", "MS73-HB1");
        assertThat(boards.get(0).enabled()).isFalse();
        assertThat(boards.get(0).selectable()).isFalse();
        assertThat(boards.get(0).blockReason()).isEqualTo("비활성 메인보드는 고를 수 없습니다.");
        assertThat(boards.get(1).selectable()).isTrue();
        assertThat(boards.get(1).blockReason()).isNull();
        assertThat(boards.get(1).biosList()).isEmpty(); // 비활성 펌웨어와 미검증 펌웨어 모두 배제
    }

    private static BoardModel boardOf(Long id, String modelName, boolean enabled) {
        BoardModel board = Mockito.mock(BoardModel.class);
        given(board.getId()).willReturn(id);
        given(board.getModelName()).willReturn(modelName);
        given(board.getVendor()).willReturn(com.example.serverprovision.management.board.enums.Vendor.GIGABYTE);
        given(board.isEnabled()).willReturn(enabled);
        given(board.getSupport()).willReturn(com.example.serverprovision.management.board.vo.BoardSupport.initial());
        return board;
    }

    @Test
    @DisplayName("findOSOptions — Windows 계열은 WINDOWS 판별자로 실리고 소스 미준비면 차단 사유, 리눅스는 계열 차단 사유 (E4-1-a-2 D-4)")
    void findOSOptions_includesWindowsAndMarksLinuxBlocked() {
        // 설치 소스 미준비(파일 없음) — Windows 옵션은 실리되 SOURCE_BLOCK_REASON 으로 disabled 된다.
        OSMetadata rocky = Mockito.mock(OSMetadata.class);
        given(rocky.getId()).willReturn(1L);
        given(rocky.getOsName()).willReturn(OSName.ROCKY_LINUX);
        given(rocky.getOsVersion()).willReturn("9.4");
        given(rocky.isEnabled()).willReturn(true);
        given(rocky.isDeprecated()).willReturn(false);
        // U2-4 — 사용 가능한 ISO 가 없는 OS 는 옵션에서 제외되므로 usable ISO 1개 스텁.
        // 환경/그룹은 ISO 제공 관계 스코프(사용자 확정 2026-07-11): env 의 그룹 ∩ ISO 제공 그룹 계산 검증 겸용.
        var usableIso = Mockito.mock(com.example.serverprovision.management.os.entity.ISO.class);
        Mockito.lenient().when(usableIso.getId()).thenReturn(50L);
        Mockito.lenient().when(usableIso.isDeleted()).thenReturn(false);
        Mockito.lenient().when(usableIso.isEnabled()).thenReturn(true);
        Mockito.lenient().when(usableIso.isDeprecated()).thenReturn(false);
        Mockito.lenient().when(usableIso.getIsoPath()).thenReturn("/isos/rocky-9.4.iso");
        Mockito.lenient().when(usableIso.getName()).thenReturn("Rocky 9.4 DVD");
        var providedGroup = Mockito.mock(com.example.serverprovision.management.os.entity.OSPackageGroup.class);
        Mockito.lenient().when(providedGroup.getId()).thenReturn(10L);
        Mockito.lenient().when(providedGroup.getDisplayName()).thenReturn("Development Tools");
        var unprovidedGroup = Mockito.mock(com.example.serverprovision.management.os.entity.OSPackageGroup.class);
        Mockito.lenient().when(unprovidedGroup.getId()).thenReturn(99L);
        var env = Mockito.mock(com.example.serverprovision.management.os.entity.OSEnvironment.class);
        Mockito.lenient().when(env.getId()).thenReturn(5L);
        Mockito.lenient().when(env.getDisplayName()).thenReturn("Minimal Install");
        // 환경 허용 그룹에는 10·99 가 있으나 ISO 는 10 만 제공 → groupIds 는 10 만 남아야 한다.
        Mockito.lenient().when(env.getGroups()).thenReturn(List.of(providedGroup, unprovidedGroup));
        Mockito.lenient().when(usableIso.getProvidedEnvironments()).thenReturn(List.of(env));
        Mockito.lenient().when(usableIso.getProvidedPackageGroups()).thenReturn(List.of(providedGroup));
        Mockito.lenient().when(usableIso.selectableGroupIds(env)).thenCallRealMethod();   // U13 — 선택지 식은 ISO 도메인 메서드
        given(rocky.getIsos()).willReturn(List.of(usableIso));
        // R11 — Windows 계열은 이제 옵션에 실린다(식별 전용 기록의 대상). ISO 규칙은 계열 무관 유지.
        OSMetadata windows = Mockito.mock(OSMetadata.class);
        given(windows.getId()).willReturn(2L);
        given(windows.getOsName()).willReturn(OSName.WINDOWS_SERVER);
        given(windows.getOsVersion()).willReturn("2025");
        given(windows.isEnabled()).willReturn(true);
        given(windows.isDeprecated()).willReturn(false);
        var winIso = Mockito.mock(com.example.serverprovision.management.os.entity.ISO.class);
        Mockito.lenient().when(winIso.getId()).thenReturn(60L);
        Mockito.lenient().when(winIso.isDeleted()).thenReturn(false);
        Mockito.lenient().when(winIso.isEnabled()).thenReturn(true);
        Mockito.lenient().when(winIso.isDeprecated()).thenReturn(false);
        Mockito.lenient().when(winIso.getIsoPath()).thenReturn("/isos/win2025.iso");
        Mockito.lenient().when(winIso.getName()).thenReturn("Windows 2025 표준");
        Mockito.lenient().when(winIso.getProvidedEnvironments()).thenReturn(List.of());
        Mockito.lenient().when(winIso.getProvidedPackageGroups()).thenReturn(List.of());
        given(windows.getIsos()).willReturn(List.of(winIso));
        OSMetadata disabledOs = Mockito.mock(OSMetadata.class);
        given(disabledOs.isEnabled()).willReturn(false);
        given(osMetadataRepository.findAllByIsDeletedFalseOrderByOsNameAscCreatedAtDesc())
                .willReturn(List.of(rocky, windows, disabledOs));
        String sourceReason = "Windows 설치 소스가 준비되지 않았습니다.";
        Mockito.lenient().when(osInstallTargetPolicy.blockReason(rocky)).thenReturn(null);
        Mockito.lenient().when(osInstallTargetPolicy.blockReason(windows)).thenReturn(sourceReason);

        List<SettingOSOptionGroupResponse> groups = service.findOSOptions();

        // 차단 사유는 정책 빈이 정한 문장 그대로 실린다(E4-1-b-2 — Rocky 는 고를 수 있고 Windows 는 소스 미준비 사유).
        assertThat(groups).hasSize(2);
        assertThat(groups.get(0).osLabel()).isEqualTo("Rocky Linux");
        var rockyOption = groups.get(0).osList().get(0);
        assertThat(rockyOption.osName()).isEqualTo("ROCKY_LINUX");
        assertThat(rockyOption.osFamily()).isEqualTo(OSFamily.RHEL_BASED);
        assertThat(rockyOption.installBlockReason()).isNull();
        assertThat(rockyOption.label()).startsWith("Rocky Linux ");
        assertThat(groups.get(1).osLabel()).isEqualTo("Windows Server");
        var windowsOption = groups.get(1).osList().get(0);
        assertThat(windowsOption.osFamily()).isEqualTo(OSFamily.WINDOWS);
        assertThat(windowsOption.installBlockReason()).isEqualTo(sourceReason);
        assertThat(windowsOption.isoList()).singleElement().extracting(i -> i.name()).isEqualTo("Windows 2025 표준");
        // ISO 선택지 — 파일 이름이 아니라 ISO 이름을 보인다(MA9). 환경/그룹은 ISO 제공 스코프.
        var isoOption = groups.get(0).osList().get(0).isoList().get(0);
        assertThat(isoOption.name()).isEqualTo("Rocky 9.4 DVD");
        assertThat(isoOption.packageGroups()).singleElement()
                .extracting(o -> o.id()).isEqualTo(10L);
        // 환경의 groupIds = 환경 허용(10,99) ∩ ISO 제공(10) = [10].
        assertThat(isoOption.environments()).singleElement()
                .extracting(e -> e.groupIds()).isEqualTo(List.of(10L));
    }

    // ==== U4-1-1 — RAID 카드 선택지 · 상세의 카드명 해석 =====================================

    private static com.example.serverprovision.management.raidcard.entity.RaidCard raidCard(
            Long id, String model, boolean enabled, boolean deprecated, List<com.example.serverprovision.management.raidcard.enums.RaidLevel> levels, int cacheGb) {
        var card = com.example.serverprovision.management.raidcard.entity.RaidCard.builder()
                .id(id).vendor(com.example.serverprovision.management.raidcard.enums.RaidCardVendor.GIGABYTE).modelName(model)
                .supportedRaidLevels(com.example.serverprovision.management.raidcard.vo.SupportedRaidLevels.of(levels))
                .cacheCapacity(com.example.serverprovision.management.raidcard.vo.CacheCapacity.ofGigabytes(cacheGb))
                .chipFamily(com.example.serverprovision.management.raidcard.enums.RaidChipFamily.MEGARAID)   // E3.5-6 — 옵션 응답이 계열을 읽는다
                .ownEnabled(enabled).ownDeprecated(deprecated).isDeleted(false)
                .build();
        card.recomputeEffective();
        return card;
    }

    @Test
    @DisplayName("findRaidCardOptions — disabled 배제 · deprecated 포함 · blockReasons 는 못 만드는 레벨만 · hasCache 전달 (U4-1-1)")
    void findRaidCardOptions_mapsCardsWithJudgmentMaterial() {
        var levels01 = List.of(com.example.serverprovision.management.raidcard.enums.RaidLevel.RAID0,
                com.example.serverprovision.management.raidcard.enums.RaidLevel.RAID1);
        given(raidCardRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc()).willReturn(List.of(
                raidCard(1L, "CRA3338", true, false, levels01, 0),
                raidCard(2L, "9361-8i", true, true, List.of(com.example.serverprovision.management.raidcard.enums.RaidLevel.values()), 2),
                raidCard(3L, "OFF", false, false, levels01, 0)));

        var groups = service.findRaidCardOptions();

        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).vendorDisplay()).isEqualTo("GIGABYTE");
        var cards = groups.get(0).cards();
        assertThat(cards).extracting(c -> c.id()).containsExactly(1L, 2L); // disabled(3) 배제
        var cra = cards.get(0);
        assertThat(cra.hasCache()).isFalse();
        assertThat(cra.supportedLevels()).containsExactly(
                com.example.serverprovision.management.raidcard.enums.RaidLevel.RAID0,
                com.example.serverprovision.management.raidcard.enums.RaidLevel.RAID1);
        assertThat(cra.blockReasons()).containsOnlyKeys(
                com.example.serverprovision.management.raidcard.enums.RaidLevel.RAID5,
                com.example.serverprovision.management.raidcard.enums.RaidLevel.RAID6,
                com.example.serverprovision.management.raidcard.enums.RaidLevel.RAID10);
        assertThat(cra.blockReasons().get(com.example.serverprovision.management.raidcard.enums.RaidLevel.RAID5))
                .contains("RAID5 를 만들 수 없는 카드입니다");
        var avago = cards.get(1);
        assertThat(avago.hasCache()).isTrue();
        assertThat(avago.blockReasons()).isEmpty();
        assertThat(avago.deprecated()).isTrue();
    }

    @Test
    @DisplayName("findDetail — references.raidCards 는 살아 있는 카드만 이름을 담고, 사라진 카드 id 는 비워 둔다 (U4-1-1 소프트참조)")
    void findDetail_resolvesRaidCardName_orLeavesGoneUnresolved() {
        given(referenceInspectors.inspectorFor(org.mockito.ArgumentMatchers.any())).willReturn(inspector);
        given(inspector.describeDeprecatedReferences(org.mockito.ArgumentMatchers.any())).willReturn(List.of());
        given(assignmentUsageInspector.countReferencing(org.mockito.ArgumentMatchers.any())).willReturn(0L);

        var install = new com.example.serverprovision.provisioning.setting.dto.request.RaidConfigurationRequest(7L, List.of(),
                com.example.serverprovision.provisioning.setting.dto.request.VolumePriorityRuleRequest.defaults());
        SettingDefinition definition = SettingDefinition.builder().name("raid")
                .processes(List.of(new SettingProcess(new ProcessPayload(install)))).build();
        given(repository.findById(1L)).willReturn(Optional.of(definition));

        // 살아 있는 카드 → 이름 해석
        given(raidCardRepository.findByIdAndIsDeletedFalse(7L)).willReturn(Optional.of(
                raidCard(7L, "CRA3338", true, false, List.of(com.example.serverprovision.management.raidcard.enums.RaidLevel.RAID1), 0)));
        assertThat(service.findDetail(1L).references().raidCards()).containsEntry(7L, "GIGABYTE CRA3338");

        // 사라진(soft-delete) 카드 → 맵에 없음 = 템플릿이 "(사라진 카드 #7)" 로 그린다
        given(raidCardRepository.findByIdAndIsDeletedFalse(7L)).willReturn(Optional.empty());
        assertThat(service.findDetail(1L).references().raidCards()).doesNotContainKey(7L);
    }

    // ==== E4-1-a-2 — Windows 설치 이미지 선택지 · 소스 준비 시 Windows 허용 · 상세 대조 배지 =============================

    private static final com.example.serverprovision.execution.wininstall.vo.WindowsImageName STANDARD_IMAGE_NAME =
            new com.example.serverprovision.execution.wininstall.vo.WindowsImageName("Windows Server 2025 SERVERSTANDARD");

    private static InstallSourceSnapshot readySnapshot() {
        return InstallSourceSnapshot.present(List.of(new com.example.serverprovision.execution.wininstall.catalog.WindowsImage(
                2, STANDARD_IMAGE_NAME, "Windows Server 2025 Standard (데스크톱 환경)", "ServerStandard", "Server", "ko-KR", "10.0.26100.1742")),
                1L, java.time.Instant.now());
    }

    private static OSMetadata windowsOsWithUsableIso() {
        OSMetadata windows = Mockito.mock(OSMetadata.class);
        given(windows.getId()).willReturn(2L);
        given(windows.getOsName()).willReturn(OSName.WINDOWS_SERVER);
        given(windows.getOsVersion()).willReturn("2025");
        given(windows.isEnabled()).willReturn(true);
        given(windows.isDeprecated()).willReturn(false);
        var winIso = Mockito.mock(com.example.serverprovision.management.os.entity.ISO.class);
        Mockito.lenient().when(winIso.getId()).thenReturn(60L);
        Mockito.lenient().when(winIso.isDeleted()).thenReturn(false);
        Mockito.lenient().when(winIso.isEnabled()).thenReturn(true);
        Mockito.lenient().when(winIso.isDeprecated()).thenReturn(false);
        Mockito.lenient().when(winIso.getIsoPath()).thenReturn("/isos/win2025.iso");
        Mockito.lenient().when(winIso.getProvidedEnvironments()).thenReturn(List.of());
        Mockito.lenient().when(winIso.getProvidedPackageGroups()).thenReturn(List.of());
        given(windows.getIsos()).willReturn(List.of(winIso));
        return windows;
    }

    @Test
    @DisplayName("findOSOptions — 설치 소스가 준비되면 Windows 옵션은 차단 사유 없이(installBlockReason null) 실린다")
    void findOSOptions_readySource_allowsWindows() {
        OSMetadata windows = windowsOsWithUsableIso(); // 스텁 안에서 스텁하지 않는다(UnfinishedStubbing)
        given(osMetadataRepository.findAllByIsDeletedFalseOrderByOsNameAscCreatedAtDesc()).willReturn(List.of(windows));

        var groups = service.findOSOptions();

        var option = groups.get(0).osList().get(0);
        assertThat(option.osFamily()).isEqualTo(OSFamily.WINDOWS);
        assertThat(option.installBlockReason()).isNull();
    }

    @Test
    @DisplayName("findWindowsImageOptions — 카탈로그 이미지 그대로(이름 · 표시명 · 설치 형태 · 에디션 · index), 미준비면 빈 목록")
    void findWindowsImageOptions_mapsCatalog() {
        given(windowsImageCatalog.snapshot()).willReturn(readySnapshot());
        var options = service.findWindowsImageOptions();
        assertThat(options).singleElement().satisfies(o -> {
            assertThat(o.name()).isEqualTo("Windows Server 2025 SERVERSTANDARD");
            assertThat(o.displayName()).isEqualTo("Windows Server 2025 Standard (데스크톱 환경)");
            assertThat(o.installationType()).isEqualTo("Server");
            assertThat(o.editionId()).isEqualTo("ServerStandard");
            assertThat(o.index()).isEqualTo(2);
        });

        given(windowsImageCatalog.snapshot()).willReturn(InstallSourceSnapshot.missing());
        assertThat(service.findWindowsImageOptions()).isEmpty();
    }

    @Test
    @DisplayName("findDetail — Windows 단계의 references.windowsImages 에 표시명 + 대조 배지(일치 · 소스 미준비 · 소스에 없음), 이미지 없는 구 저장본은 항목 없음")
    void findDetail_windowsImagePresence() {
        given(referenceInspectors.inspectorFor(org.mockito.ArgumentMatchers.any())).willReturn(inspector);
        given(inspector.describeDeprecatedReferences(org.mockito.ArgumentMatchers.any())).willReturn(List.of());
        given(assignmentUsageInspector.countReferencing(org.mockito.ArgumentMatchers.any())).willReturn(0L);
        var windows = new com.example.serverprovision.provisioning.setting.dto.request.WindowsInstallationRequest(2L, 60L,
                STANDARD_IMAGE_NAME, new com.example.serverprovision.provisioning.setting.dto.request.WindowsAdministratorPasswordRequest("S3rver!2025", false));
        given(repository.findById(1L)).willReturn(Optional.of(SettingDefinition.builder().name("윈도우 세팅")
                .processes(List.of(new SettingProcess(new ProcessPayload(windows)))).build()));

        given(windowsImageCatalog.snapshot()).willReturn(readySnapshot());
        var matched = service.findDetail(1L).references().windowsImages().get("Windows Server 2025 SERVERSTANDARD");
        assertThat(matched.displayName()).isEqualTo("Windows Server 2025 Standard (데스크톱 환경)");
        assertThat(matched.presence()).isEqualTo(com.example.serverprovision.provisioning.setting.enums.WindowsImagePresence.MATCHED);

        given(windowsImageCatalog.snapshot()).willReturn(InstallSourceSnapshot.missing());
        var notReady = service.findDetail(1L).references().windowsImages().get("Windows Server 2025 SERVERSTANDARD");
        assertThat(notReady.presence()).isEqualTo(com.example.serverprovision.provisioning.setting.enums.WindowsImagePresence.SOURCE_NOT_READY);
        assertThat(notReady.displayName()).isEqualTo("Windows Server 2025 SERVERSTANDARD"); // 소스에 없으면 이름 그대로

        var datacenter = new com.example.serverprovision.provisioning.setting.dto.request.WindowsInstallationRequest(2L, 60L,
                new com.example.serverprovision.execution.wininstall.vo.WindowsImageName("Windows Server 2025 SERVERDATACENTER"),
                new com.example.serverprovision.provisioning.setting.dto.request.WindowsAdministratorPasswordRequest("S3rver!2025", false));
        given(repository.findById(2L)).willReturn(Optional.of(SettingDefinition.builder().name("DC 세팅")
                .processes(List.of(new SettingProcess(new ProcessPayload(datacenter)))).build()));
        given(windowsImageCatalog.snapshot()).willReturn(readySnapshot());
        assertThat(service.findDetail(2L).references().windowsImages().get("Windows Server 2025 SERVERDATACENTER").presence())
                .isEqualTo(com.example.serverprovision.provisioning.setting.enums.WindowsImagePresence.NOT_IN_SOURCE);

        var legacy = new com.example.serverprovision.provisioning.setting.dto.request.WindowsInstallationRequest(2L, 60L, null, null);
        given(repository.findById(3L)).willReturn(Optional.of(SettingDefinition.builder().name("구 저장본")
                .processes(List.of(new SettingProcess(new ProcessPayload(legacy)))).build()));
        assertThat(service.findDetail(3L).references().windowsImages()).isEmpty();
    }

    // ==== E4-1-b-2 D-12 — OS · ISO 검색 팝업 행 =====================================================

    private static OSMetadata realOs(long id, OSName name, String version, String... isoPaths) {
        OSMetadata os = OSMetadata.builder().osName(name).osVersion(version).isEnabled(true).isDeleted(false).build();
        org.springframework.test.util.ReflectionTestUtils.setField(os, "id", id);
        long isoId = id * 100;
        for (String path : isoPaths) {
            var iso = com.example.serverprovision.management.os.entity.ISO.builder()
                    .osMetadata(os).isoPath(path).name(path.replaceAll(".*/", "")).isEnabled(true).isDeleted(false).build();
            org.springframework.test.util.ReflectionTestUtils.setField(iso, "id", isoId++);
            os.getIsos().add(iso);
        }
        return os;
    }

    @Test
    @DisplayName("findOSOptions(E4-1-b-2) — 화면 이름 · root SSH(Rocky 10) · 쓸 수 있는 ISO 없는 OS 제외 · 등록 실패 ISO 는 사유(blockReason)")
    void findOSOptions_rhelDetails() {
        OSMetadata rocky10 = realOs(2L, OSName.ROCKY_LINUX_10, "10.0", "/isos/Rocky-10.0-x86_64-dvd.iso", "/isos/Rocky-11.0-fake.iso");
        OSMetadata noIso = realOs(3L, OSName.ROCKY_LINUX_8, "8.10");
        rocky10.getIsos().get(1).markRegistrationFailed("ISO 의 실제 버전(Rocky Linux 11.0)과 등록한 OS 버전(Rocky Linux 10.0)이 다릅니다.");
        given(osMetadataRepository.findAllByIsDeletedFalseOrderByOsNameAscCreatedAtDesc()).willReturn(List.of(rocky10, noIso));

        var groups = service.findOSOptions();

        assertThat(groups).singleElement().satisfies(g -> assertThat(g.osLabel()).isEqualTo("Rocky Linux 10"));   // S23-1 — 묶음 = OS 상수(배포판과 메이저)
        var option = groups.get(0).osList().get(0);
        assertThat(option.label()).isEqualTo("Rocky Linux 10.0");
        assertThat(option.rootSshSupported()).isTrue();
        assertThat(option.osFamily()).isEqualTo(OSFamily.RHEL_BASED);
        assertThat(option.isoList()).extracting(SettingOSOptionResponse.IsoOption::blockReason)
                .containsExactly(null, "등록에 실패한 ISO 입니다. ISO 의 실제 버전(Rocky Linux 11.0)과 등록한 OS 버전(Rocky Linux 10.0)이 다릅니다.");
        assertThat(option.isoList()).extracting(SettingOSOptionResponse.IsoOption::registrationFailure)
                .containsExactly(null, "ISO 의 실제 버전(Rocky Linux 11.0)과 등록한 OS 버전(Rocky Linux 10.0)이 다릅니다.");
        assertThat(option.isoList().get(0).path()).isEqualTo("/isos/Rocky-10.0-x86_64-dvd.iso");
    }
}
