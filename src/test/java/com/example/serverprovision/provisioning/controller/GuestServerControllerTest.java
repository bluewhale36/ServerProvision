package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.support.FixedClockTestConfig;
import org.springframework.context.annotation.Import;
import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.dto.response.GuestServerSummaryResponse;
import com.example.serverprovision.execution.enums.DiscoveryStage;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.service.GuestServerCommandService;
import com.example.serverprovision.execution.service.GuestServerQueryService;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentFormResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentPlanResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.DefinitionOptionResponse;
import com.example.serverprovision.provisioning.assignment.service.AssignmentCommandService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentQueryService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentStartService;
import com.example.serverprovision.provisioning.assignment.service.ProvisioningStartBlocks;
import com.example.serverprovision.provisioning.assignment.service.StartBlockVerdict;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
import com.example.serverprovision.provisioning.group.service.GuestServerGroupQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * U1 CP4 — {@link GuestServerController} 통합 테스트 (목록 / 상세 / 인라인수정 / 회수).
 * Mocking 은 execution application service 단까지만 — controller 의 redirect/view 선택 + BindingResult 인라인 +
 * {@code @ControllerAdvice} 예외 매핑은 실제로 실행된다.
 */
@Import(FixedClockTestConfig.class)
@WebMvcTest(controllers = GuestServerController.class)
class GuestServerControllerTest {

    @Autowired MockMvc mvc;

    @MockitoBean GuestServerQueryService queryService;

    @MockitoBean com.example.serverprovision.execution.service.GuestPowerControlService guestPowerControlService;
    @MockitoBean GuestServerCommandService commandService;
    // U3-1 — 컨트롤러 신규 협력자(할당 스냅샷). 상세 렌더가 계획 rail 을 조립하므로 plannedPhasesOf 를 스텁한다.
    @MockitoBean AssignmentCommandService assignmentCommandService;
    @MockitoBean AssignmentQueryService assignmentQueryService;
    @MockitoBean AssignmentStartService assignmentStartService;
    @MockitoBean ProvisioningStartBlocks provisioningStartBlocks;   // S23-2-3
    @MockitoBean com.example.serverprovision.execution.collection.service.BiosCollectionQueryService biosCollectionQueryService;
    /** BIOS 자료 수집의 판 기본값: 버튼 없음, 수집 기록 없음. 수집 화면을 검사하는 테스트가 따로 덮는다. */
    @org.junit.jupiter.api.BeforeEach
    void noBiosCollectionByDefault() {
        org.mockito.BDDMockito.given(biosCollectionQueryService.panelOf(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .willReturn(new com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse(
                        false, java.util.List.of(), java.util.List.of(), false, null));
    }

    /** S23-2-3 — 개시 사유 판정 기본값: 막는 사유 없음. 개시 화면을 검사하는 테스트가 따로 덮는다. */
    @org.junit.jupiter.api.BeforeEach
    void openStartBlocksByDefault() {
        org.mockito.BDDMockito.given(provisioningStartBlocks.of(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .willReturn(new StartBlockVerdict(java.util.List.of(), false));
    }
    @MockitoBean SettingQueryService settingQueryService;
    // U3-4 — 목록이 소속 그룹 배지를 합성하므로 컨트롤러가 이 빈을 요구한다.
    @MockitoBean GuestServerGroupQueryService groupQueryService;
    @MockitoBean com.example.serverprovision.execution.service.GuestServerLookupService lookupService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @BeforeEach
    void stubAssignmentPlan() {
        given(assignmentQueryService.plannedPhasesOf(any(UUID.class)))
                .willReturn(AssignmentPlanResponse.unassigned());
        // U3-5-a — 할당 폼 재료. 판정은 별도 테스트가 다루므로 여기서는 차단 없이 그대로 통과시킨다
        // (기존 시나리오의 관심사는 선택지 렌더 · 개시 버튼 노출이지 할당 가능성이 아니다).
        given(assignmentQueryService.assignmentForm(any(UUID.class), anyList()))
                .willAnswer(invocation -> new AssignmentFormResponse(null,
                        invocation.<java.util.List<SettingSummaryResponse>>getArgument(1).stream()
                                .map(summary -> new DefinitionOptionResponse(summary, null, null))
                                .toList()));
    }

    private GuestServerSummaryResponse summary(UUID id) {
        return new GuestServerSummaryResponse(
                id, "web-01", UUID.randomUUID(), Vendor.GIGABYTE, "MS73-HB1-000",
                GuestServerStatus.REGISTERED, ProvisioningPhase.BOOTSTRAPPING,
                IpAddressVO.of("10.20.3.11"), LocalDateTime.now(),
                null, false, null, com.example.serverprovision.execution.enums.GuestSilence.NOT_EXPECTED,    // E1-2·S7 — 접촉 관찰(lastSeenAt·contactActive·remaining) 기본 fixture
                null, null);         // U3-4 — 스펙 미수집 서버는 그룹 키·라벨이 없다
    }

    private GuestServerDetailResponse detail(UUID id) {
        return new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.REGISTERED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,   // E1-2 — 접촉 관찰 없음 fixture
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.IPXE_REGISTERED, null, null, null, null, null, List.of()),
                List.of(),
                new GuestServerDetailResponse.Progress(
                        ProvisioningPhase.DIAGNOSE_LINUX, LocalDateTime.now(),
                        null, null, null, null, true, false, false, false, false),   // E1-0a 미개시 + E1-2 액션 플래그 (ES-2: phaseMeta 소멸 · seed phase 파생)
                null,   // E2-1-b firmwarePlan — 펌웨어 단계 미보유 fixture
                null,   // E2-2 firmwareFlash — 집행 미착수 fixture
                null,   // E2-4 firmwareSetting — 집행 미착수 fixture
                null,   // E4-1-a-3 windowsInstall — 창 밖 fixture
                null,   // E3.5-2 raidPlan — 계획 창 밖 fixture
                List.of(),   // E3.5-4 raidVolumes — 검증 통과 전 fixture
                List.of());
    }

    /** E1.5 — BMC 가 검출된 상세 fixture(전원 카드가 버튼을 그리는 조건). */
    private GuestServerDetailResponse detailWithBmc(UUID id) {
        return new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.REGISTERED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "QG260700082",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null,
                        IpAddressVO.of("192.168.10.21"), null, null, List.of()),
                List.of(),
                new GuestServerDetailResponse.Progress(
                        ProvisioningPhase.BOOTSTRAPPING, LocalDateTime.now(), null,
                        null, null, null, true, false, false, false, false),
                null,   // E2-1-b firmwarePlan
                null,   // E2-2 firmwareFlash
                null,   // E2-4 firmwareSetting
                null,   // E4-1-a-3 windowsInstall — 창 밖 fixture
                null,   // E3.5-2 raidPlan
                List.of(),   // E3.5-4 raidVolumes
                List.of());
    }

    /** E3.5-5-a — 계획 카드에 카드 대조 예고를 그리기 위한 fixture(계획 갈래는 빈 볼륨). */
    private GuestServerDetailResponse detailWithCardCheck(UUID id, GuestServerDetailResponse.RaidCardCheck cardCheck) {
        var branch = new GuestServerDetailResponse.RaidPlanBranch("정책 무관", null, null, false,
                List.of(), List.of(), List.of(), List.of(), null);
        return detailWithPlan(id, branch, cardCheck);
    }

    private GuestServerDetailResponse detailWithPlan(UUID id, GuestServerDetailResponse.RaidPlanBranch branch,
                                                     GuestServerDetailResponse.RaidCardCheck cardCheck) {
        return new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.REGISTERED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, List.of()),
                List.of(),
                new GuestServerDetailResponse.Progress(
                        ProvisioningPhase.DIAGNOSE_LINUX, LocalDateTime.now(),
                        null, null, null, null, true, false, false, false, false),
                null, null, null, null,   // firmwarePlan · firmwareFlash · firmwareSetting · windowsInstall(E4-1-a-3)
                new GuestServerDetailResponse.RaidPlanPreview(false, List.of(branch), cardCheck),
                List.of(),
                List.of());
    }

    private static GuestServerDetailResponse.RaidCardCheck check(
            com.example.serverprovision.execution.engine.raid.RaidCardMatchVerdict verdict, String specified, String observed) {
        return new GuestServerDetailResponse.RaidCardCheck(verdict, 7L, "MegaRAID SAS 9361-8i", specified, observed);
    }

    @Test
    @DisplayName("R21-2 — 계획 볼륨 표는 볼륨마다 실리는 VD 파라미터를 보조 행의 접는 목록으로 보이고, 축이 없는 볼륨에는 행을 내지 않는다")
    void detail_planVolumeShowsVdParameters() throws Exception {
        UUID id = UUID.randomUUID();
        var vd = new com.example.serverprovision.provisioning.setting.dto.request.VdParameters(
                com.example.serverprovision.provisioning.setting.enums.VdWritePolicy.WRITE_THROUGH,
                null, null, null, null, null, null, null);
        var withVd = new GuestServerDetailResponse.PlannedVolumeView("spvR1V1", "RAID1", "252:0, 252:1", "479.56 GB",
                com.example.serverprovision.execution.engine.raid.PlannedVolumeRole.OS, vd);
        var noAxis = new GuestServerDetailResponse.PlannedVolumeView("spvR2V1", "RAID5", "252:2, 252:3, 252:4", "1.2 TB",
                com.example.serverprovision.execution.engine.raid.PlannedVolumeRole.DATA, null);
        var branch = new GuestServerDetailResponse.RaidPlanBranch("정책 무관", null, null, false,
                List.of(withVd, noAxis), List.of(), List.of(), List.of(), null);
        given(queryService.findDetail(id)).willReturn(detailWithPlan(id, branch, check(
                com.example.serverprovision.execution.engine.raid.RaidCardMatchVerdict.MATCH, "1000:9361", "1000:9361")));

        String html = mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">기본값과 다른 값 1개<")))
                .andExpect(content().string(containsString(">Write Through<")))
                .andExpect(content().string(containsString(">256 KB (기본값)<")))
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(html.split("class=\"n-tr-sub\"", -1)).hasSize(2);   // 축이 있는 볼륨 하나만
    }

    // ==== E3.5-5-a — 카드 대조 예고 렌더(문구 키 execution.raid-card-check.*) ====

    @Test
    @DisplayName("E3.5-5-a — MISMATCH · NOT_DETECTED 는 붉은 예고에 지정 · 감지 Subsystem 과 집행 실패 코드를 적는다")
    void detail_rendersMismatchAndNotDetected() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithCardCheck(id, check(
                com.example.serverprovision.execution.engine.raid.RaidCardMatchVerdict.MISMATCH, "1000:9361", "1458:3008")));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("이대로 개시하면 RAID 구성 단계에서 실패합니다")))
                .andExpect(content().string(containsString("1458:3008")))
                .andExpect(content().string(containsString("class=\"n-alert n-alert-warning\"")))   // S22-3 — 진행을 막지 않는 예고라 노랑
                .andExpect(content().string(containsString("카드 자원의 Subsystem 을 고쳐야 합니다")))
                .andExpect(content().string(containsString("href=\"/management/raidcard?selectId=7\"")));   // CP5 F-3 — 다음 행동의 자리로

        UUID id2 = UUID.randomUUID();
        given(queryService.findDetail(id2)).willReturn(detailWithCardCheck(id2, check(
                com.example.serverprovision.execution.engine.raid.RaidCardMatchVerdict.NOT_DETECTED, "1000:9361", null)));
        mvc.perform(get("/provisioning/server/{id}", id2))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("감지하지 못했습니다. 이대로 개시하면 RAID 구성 단계에서 실패합니다")));
    }

    @Test
    @DisplayName("E3.5-5-a — MATCH 는 일치 문구, UNVERIFIABLE 은 '확정되지 않아 대조할 수 없습니다', NOT_APPLICABLE 은 줄 자체가 없다")
    void detail_rendersMatchUnverifiableAndHidesNotApplicable() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithCardCheck(id, check(
                com.example.serverprovision.execution.engine.raid.RaidCardMatchVerdict.MATCH, "1000:9361", "1000:9361")));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("지정 카드와 감지 카드가 일치합니다 (1000:9361)")));

        UUID id2 = UUID.randomUUID();
        given(queryService.findDetail(id2)).willReturn(detailWithCardCheck(id2, check(
                com.example.serverprovision.execution.engine.raid.RaidCardMatchVerdict.UNVERIFIABLE, null, "1000:9361")));
        mvc.perform(get("/provisioning/server/{id}", id2))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Subsystem 이 확정되지 않아 대조할 수 없습니다")))
                .andExpect(content().string(containsString("class=\"n-hint\"")))            // S22-3 — 대조 불가는 진행을 막지 않는 관리 안내라 판 대신 보통 안내
                .andExpect(content().string(containsString("href=\"/management/raidcard?selectId=7\"")));

        UUID id3 = UUID.randomUUID();
        given(queryService.findDetail(id3)).willReturn(detailWithCardCheck(id3, check(
                com.example.serverprovision.execution.engine.raid.RaidCardMatchVerdict.NOT_APPLICABLE, null, "1000:9361")));
        mvc.perform(get("/provisioning/server/{id}", id3))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("대조할 수 없습니다"))))   // 키 이름은 템플릿 주석에 남으므로 문구로 판정
                .andExpect(content().string(not(containsString("로 실패합니다"))))
                .andExpect(content().string(not(containsString("일치합니다"))));
    }

    @Test
    @DisplayName("E3.5-5-a — 인벤토리 없는 서버의 빈 문구는 '진단 수집에서 감지되면 채워진다 · 카드 없는 서버는 비어 있는 것이 정상' 을 말한다")
    void detail_rendersRaidInventoryEmptyCopy() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("RAID 카드 정보가 없습니다.")))
                .andExpect(content().string(not(containsString("RAID 구성 단계에 진입하면 수집됩니다"))));   // 디스크 표 헤더는 hardwareSpec 이 있는 픽스처에서만 그려진다(CP5 A1 로 확인)
    }

    /** HF22 — 진단 보고는 왔는데(하드웨어 스펙 있음) RAID 인벤토리가 없는 서버. pcie 로 RAID 카드 유무를 바꾼다. */
    private GuestServerDetailResponse detailWithPcie(UUID id, List<com.example.serverprovision.execution.vo.HardwareSpec.PcieDevice> pcie) {
        var spec = new com.example.serverprovision.execution.vo.HardwareSpec(List.of(), List.of(), List.of(), pcie);
        GuestServerDetailResponse base = detail(id);
        var inv = base.inventory();
        return new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.REGISTERED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(inv.vendor(), inv.boardModelId(), inv.boardModelName(), inv.boardSerial(),
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, spec, null, null, null, null, List.of()),
                List.of(), base.progress(), null, null, null, null, null, List.of(), List.of());
    }

    @Test
    @DisplayName("HF22 — PCIe 에 RAID 카드가 있는데 RAID 인벤토리가 없으면 미채집 경고 + 카드 이름을 보이고 빈 문구는 숨긴다")
    void detail_warnsUncollectedRaidCard() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithPcie(id, List.of(
                com.example.serverprovision.execution.vo.HardwareSpec.PcieDevice.untagged(
                        "ae:00.0", "RAID", "Broadcom", "Broadcom / LSI MegaRAID 12GSAS/PCIe Secure SAS39xx"))));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-raid-uncollected")))
                .andExpect(content().string(containsString("카드 뒤 디스크 정보를 모으지 못했습니다")))
                .andExpect(content().string(containsString("Secure SAS39xx")))
                .andExpect(content().string(not(containsString("RAID 카드 정보가 없습니다."))));
    }

    private com.example.serverprovision.execution.vo.HardwareSpec.PcieDevice raidCard(String driver, boolean observed) {
        var d = com.example.serverprovision.execution.vo.HardwareSpec.PcieDevice.untagged(
                "ae:00.0", "RAID", "Broadcom", "Broadcom / LSI MegaRAID 12GSAS/PCIe Secure SAS39xx");
        return observed ? d.withKernelDriver(new com.example.serverprovision.execution.vo.KernelDriverObservation(driver)) : d;
    }

    @Test
    @DisplayName("R17 — 미채집 원인 4종이 카드마다 다른 안내로 보인다(관측 없음 · 계열 드라이버 · 계열 밖 · 바인딩 없음)")
    void detail_uncollectedNotice_perCause() throws Exception {
        record Case(String driver, boolean observed, String notice, String copy) {}
        for (Case c : List.of(
                new Case(null, false, "UNKNOWN", "지원하지 않는 RAID 칩이거나 수집 도구가 없습니다"),
                new Case("megaraid_sas", true, "SUPPORTED_NOT_COLLECTED", "지원하는 RAID 카드이지만"),
                new Case("mpi3mr", true, "UNSUPPORTED_CONTROLLER", "RAID 를 지원하지 않는 컨트롤러(mpi3mr)입니다"),
                new Case("", true, "DRIVER_NOT_BOUND", "진단 이미지가 이 RAID 칩을 인식하지 못해"))) {
            UUID id = UUID.randomUUID();
            given(queryService.findDetail(id)).willReturn(detailWithPcie(id, List.of(raidCard(c.driver(), c.observed()))));

            mvc.perform(get("/provisioning/server/{id}", id))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-raid-notice=\"" + c.notice() + "\"")))
                    .andExpect(content().string(containsString(c.copy())))
                    .andExpect(content().string(containsString("Secure SAS39xx")));
        }
    }

    @Test
    @DisplayName("HF22 — RAID 카드가 없는 서버는 경고 없이 종전 빈 문구")
    void detail_noRaidCard_keepsEmptyCopy() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithPcie(id, List.of(
                com.example.serverprovision.execution.vo.HardwareSpec.PcieDevice.untagged(
                        "17:00.0", "LAN_10G_UTP", "Intel", "Intel X710 10GBASE-T"))));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("data-raid-uncollected"))))
                .andExpect(content().string(containsString("RAID 카드 정보가 없습니다.")));
    }

    // ==== 성공 2xx ====================================================

    @Test
    @DisplayName("GET /provisioning/server — 목록 200 + list 뷰")
    void list_returns200() throws Exception {
        given(groupQueryService.retainExisting(any())).willAnswer(inv -> inv.getArgument(0));   // S8-6 — 그룹 조건 정리
        // U3-3 — 목록은 평면 리스트가 아니라 그룹 응답을 받는다. 그룹 렌더 자체는 전용 테스트가 덮는다.
        given(queryService.findGrouped(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).willReturn(
                new com.example.serverprovision.execution.dto.response.GuestServerListResponse(null, List.of()));

        mvc.perform(get("/provisioning/server"))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/server-list"))
                .andExpect(model().attributeExists("list"));
    }

    /**
     * 되돌아가기는 URL 파라미터가 아니라 화면 이력 스택이 맡는다(재구성).
     *
     * <p>화면이 지킬 것은 마크업 규약 둘뿐이다 — 상세의 '목록으로' 에 {@code data-nav-back} 과
     * 기본 목록 href, 목록 행에 {@code data-nav-key}. 실제 목적지는 스크립트가 스택에서 정하고,
     * 스택이 비었거나 남의 것이면 이 href 가 그대로 열린다(주소창 직접 진입 · 새로고침).</p>
     */
    @Test
    @DisplayName("상세의 '목록으로' 는 이력 스택 표기와 기본 목록 href 를 함께 갖는다")
    void detail_backLinkFollowsNavStackConvention() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-nav-back")))
                .andExpect(content().string(containsString("href=\"/provisioning/server\"")));
    }

    @Test
    @DisplayName("GET /provisioning/server/{id} — 상세 200 + detail 뷰 + updateForm")
    void detail_returns200() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/server-detail"))
                .andExpect(model().attributeExists("server", "updateForm"));
    }

    /**
     * 정의서를 고르는 자리가 상세 본문에서 모달로 옮겨갔다(U3-5-b).
     *
     * <p>상세가 지킬 것은 둘이다 — 모달을 여는 버튼이 있을 것, 그리고 <b>정의서 이름을 본문에 그리지
     * 않을 것</b>. 후자를 함께 보는 이유는 {@code <select>} 잔재가 남아도 화면은 멀쩡해 보이기 때문이다.
     * 선택지 자체의 렌더(할당 가능 정의서만 · 잠금 · 사유)는 조각을 직접 받는
     * {@code GuestServerControllerPickerTest} 가 덮는다.</p>
     */
    @Test
    @DisplayName("GET /provisioning/server/{id} — 고르는 자리는 모달이므로 상세에는 여는 버튼만 (U3-5-b)")
    void detail_rendersPickerOpenerInsteadOfSelect() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));
        given(settingQueryService.findAssignable()).willReturn(List.of(
                new SettingSummaryResponse(1L, "web-standard",
                        List.of(SettingProcessType.BASIC_UPDATE), false, true, false, LocalDateTime.now())));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"openAssignPicker\"")))
                .andExpect(content().string(containsString("/assignment/picker")))
                .andExpect(content().string(not(containsString("name=\"definitionId\" class=\"n-select\""))))
                .andExpect(content().string(not(containsString(">web-standard<"))));
    }

    @Test
    @DisplayName("POST /{id}/edit — 수정 성공 302 redirect")
    void edit_success_redirects() throws Exception {
        UUID id = UUID.randomUUID();
        given(commandService.isNameTakenByOther(eq(id), any())).willReturn(false);
        given(commandService.isSerialTakenByOther(eq(id), any())).willReturn(false);

        mvc.perform(post("/provisioning/server/{id}/edit", id)
                        .param("name", "web-01")
                        .param("modelName", "RE2108")
                        .param("serialNumber", "RE2108X")
                        .param("memo", "메모"))
                .andExpect(status().is3xxRedirection())
                // S21-1 — 폼은 관리 탭에 있다. 네이티브 제출은 PRG 에서 hash 를 잃으므로 서버가 그 탭으로 돌려보낸다.
                .andExpect(header().string("Location", "/provisioning/server/" + id + "#manage"));
    }

    // ==== S21-1 — 탭 · 단계 패널 렌더 ====================================

    @Test
    @DisplayName("상세 — 탭 4 · 개요가 기본 · 암시 단계 둘이 단계 패널로 선다(완료 = 접힘 · 현재 = 펼침)")
    void detail_rendersTabsAndImplicitPhasePanels() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));   // 진행 커서 = DIAGNOSE_LINUX · 미할당

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("data-panel=\"overview\" aria-selected=\"true\"")
                .contains("data-panel=\"hardware\" aria-selected=\"false\"")
                .contains("data-panel=\"provisioning\" aria-selected=\"false\"")
                .contains("data-panel=\"manage\" aria-selected=\"false\"")
                .contains("id=\"phase-BOOTSTRAPPING\" class=\"n-card n-phase-panel is-done\">")
                .contains("id=\"phase-DIAGNOSE_LINUX\" class=\"n-card n-phase-panel is-current\" open=\"open\"")
                .contains("정의서를 할당하면 이 서버가 밟을 단계가 여기에 정해집니다")   // 미할당 — 이후 단계 자리
                .contains("global/n-tab.js");
    }

    /** 템플릿은 속성 사이에 줄바꿈을 둔다 — 속성 순서 · 값만 보도록 공백을 한 칸으로 접는다. */
    private static String normalized(org.springframework.test.web.servlet.MvcResult result) throws Exception {
        return result.getResponse().getContentAsString().replaceAll("\\s+", " ");
    }

    @Test
    @DisplayName("POST /{id}/edit 검증 실패 재렌더 — 관리 탭이 열린 채 그려진다(activeTab)")
    void edit_rerender_opensManageTab() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));

        String html = normalized(mvc.perform(post("/provisioning/server/{id}/edit", id)
                        .param("name", "a".repeat(129)))
                .andExpect(status().isOk())
                .andExpect(model().attribute("activeTab", "manage"))
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("data-panel=\"manage\" aria-selected=\"true\"")
                .contains("data-panel=\"overview\" aria-selected=\"false\"")
                .contains("class=\"n-tab-panel is-active\" id=\"manage\"");
    }

    @Test
    @DisplayName("상세 — 실패한 서버: 머리 띠에 '실패 · 단계' · 프로비저닝 탭에 점 · 개요 실패 행에 원장 사유")
    void detail_failed_marksTabAndShowsReason() throws Exception {
        UUID id = UUID.randomUUID();
        LocalDateTime failedAt = LocalDateTime.of(2026, 9, 13, 10, 34, 0);
        var failedStep = new GuestServerDetailResponse.Step(ProvisioningPhase.RAID_CONFIGURATION,
                com.example.serverprovision.execution.enums.ProvisioningPhaseStep.RAID_APPLYING,
                com.example.serverprovision.execution.enums.ProvisioningStatus.FAILED,
                failedAt.minusMinutes(1), failedAt, "지정 카드 불일치: 집행 전 대조에서 거절됨");
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.FAILED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, null),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.RAID_CONFIGURATION, failedAt, failedAt.minusHours(1),
                        failedAt, com.example.serverprovision.execution.enums.ProvisioningPhaseStep.RAID_APPLYING, null,
                        false, false, true, false, false),
                null, null, null, null, null, List.of(), List.of(failedStep)));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("RAID 구성 실패")
                .contains("data-live=\"alert-band\"")                 // S22-3 경보 띠 — 실패 단계와 사유
                .contains("RAID 구성 실패")
                .contains("<a href=\"#provisioning\">실패한 단계 보기</a>")
                .contains("지정 카드 불일치: 집행 전 대조에서 거절됨")
                .contains("id=\"phase-RAID_CONFIGURATION\" class=\"n-card n-phase-panel is-failed\" open=\"open\"")
                .contains("/provisioning/server/" + id + "/retry\"");
    }

    @Test
    @DisplayName("HF66 · 상세 — 펌웨어 업데이트를 수동 실패 전환으로 닫았어도(실패 지점 표시값 없음) 재시도의 전원 안내가 보인다")
    void detail_manualFirmwareFailure_showsRetryPowerHint() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(failedDetail(id, ProvisioningPhase.FIRMWARE_UPDATING, true));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("재시도하면 서버 전원을 껐다 켭니다.")));
    }

    @Test
    @DisplayName("HF66 · 상세 — 펌웨어가 아닌 단계의 실패에는 재시도의 전원 안내가 없다")
    void detail_nonFirmwareFailure_hasNoRetryPowerHint() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(failedDetail(id, ProvisioningPhase.OS_INSTALLING, false));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("재시도하면 서버 전원을 껐다 켭니다."))));
    }

    /** 운영자가 수동 실패 전환으로 닫은 실패. 실패 지점 표시값은 비어 있고, 재시도가 다시 시작할 자리가 펌웨어 업데이트인지만 다르다. */
    private static GuestServerDetailResponse failedDetail(UUID id, ProvisioningPhase phase, boolean firmwarePhaseFailure) {
        LocalDateTime failedAt = LocalDateTime.of(2026, 12, 22, 15, 0, 0);
        return new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.FAILED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, null),
                List.of(),
                new GuestServerDetailResponse.Progress(phase, failedAt, failedAt.minusHours(1), failedAt, null, null,
                        false, false, true, null, false, firmwarePhaseFailure,
                        com.example.serverprovision.execution.enums.GuestSilence.NOT_EXPECTED),
                null, null, null, null, null, List.of(), List.of());
    }

    @Test
    @DisplayName("상세: 시스템이 이 서버의 처리를 연달아 끝내지 못하면 경보 띠가 단계 이름, 처음 멈춘 때, 다음 행동을 알린다")
    void detail_stalled_showsTheStallAlert() throws Exception {
        UUID id = UUID.randomUUID();
        LocalDateTime startedAt = LocalDateTime.of(2026, 12, 4, 16, 10, 0);
        LocalDateTime since = LocalDateTime.of(2026, 12, 4, 16, 20, 31);
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.PROVISIONING, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, null),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.FIRMWARE_UPDATING, startedAt, startedAt,
                        null, null, null, false, false, false, false, true),
                null, null, null, null, null, List.of(), List.of(),
                new GuestServerDetailResponse.Stall(since)));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("<strong>펌웨어 업데이트 진행 불가</strong>")
                .contains("2026-12-04 16:20:31 부터 시스템 오류로 이 단계를 진행하지 못하고 있습니다. 관리자가 시스템 로그를 확인해야 합니다.")
                .contains("<a href=\"#provisioning\">멈춘 단계 보기</a>")
                .doesNotContain("실패한 단계 보기");   // 실패 상태가 아니다
    }

    @Test
    @DisplayName("상세: 진행이 멈추지 않은 서버에는 그 경보가 없다")
    void detail_notStalled_hasNoStallAlert() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("진행 불가"))))
                .andExpect(content().string(not(containsString("멈춘 단계 보기"))));
    }

    @Test
    @DisplayName("HF24 · 상세 — 실패 + BMC 있음: [재시도 후 전원 켜기] 가 보이고 옛 '네트워크 부팅' 문구는 없다")
    void detail_failedWithBmc_showsRetryPowerOnButton() throws Exception {
        UUID id = UUID.randomUUID();
        LocalDateTime failedAt = LocalDateTime.of(2026, 11, 16, 10, 0, 0);
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.FAILED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null,
                        com.example.serverprovision.execution.vo.IpAddressVO.of("10.1.1.3"), null, null, null),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.FIRMWARE_SETTING, failedAt, failedAt.minusHours(1),
                        failedAt, com.example.serverprovision.execution.enums.ProvisioningPhaseStep.BIOS_SETTING, null,
                        false, false, true, false, false),
                null, null, null, null, null, List.of(), List.of()));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("/provisioning/server/" + id + "/retry-boot\"")
                .contains("재시도 후 전원 켜기")
                .contains("재시도를 접수한 뒤 BMC 로 전원을 켭니다. 꺼져 있으면 켜고, 켜져 있으면 재시작합니다.")
                .doesNotContain("네트워크 부팅");
    }

    @Test
    @DisplayName("상세 — 회수된 서버(CP5 F-1): 머리 띠에 단계 배지 없음 · 개요 '중단' · 스테퍼 STOPPED · 이후 단계 자리 없음 · 탭 점 없음")
    void detail_decommissioned_showsStoppedNotCurrent() throws Exception {
        UUID id = UUID.randomUUID();
        LocalDateTime decommissionedAt = LocalDateTime.of(2026, 9, 13, 11, 0, 0);
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", "회수된 서버는 전원을 조작할 수 없습니다.", "memo",
                GuestServerStatus.DECOMMISSIONED, decommissionedAt, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.IPXE_REGISTERED, null, null, null, null, null, List.of()),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.DIAGNOSE_LINUX, decommissionedAt.minusHours(1),
                        null, decommissionedAt.minusMinutes(30), null, null, false, false, false, false, false),   // 실패 뒤 회수
                null, null, null, null, null, List.of(), List.of()));
        // U3-5-a — 회수된 서버는 할당 폼이 닫힌다
        given(assignmentQueryService.assignmentForm(any(UUID.class), anyList()))
                .willReturn(new AssignmentFormResponse("회수된 서버에는 세팅 정의서를 할당할 수 없습니다.", List.of()));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("id=\"phase-DIAGNOSE_LINUX\" class=\"n-card n-phase-panel is-stopped\"")
                .contains("class=\"n-step is-stopped\"")
                .doesNotContain("회수된 서버입니다: 진행이 멈춘 자리만 남습니다")   // S22-3 SD-148 제거
                .doesNotContain("<a href=\"#provisioning\">실패한 단계 보기</a>")   // 회수된 서버에는 경보 띠가 없다
                .doesNotContain("is-current")
                .doesNotContain("정의서를 할당하면 이 서버가 밟을 단계가 여기에 정해집니다")
                .doesNotContain("실패, 진단 리눅스");
    }

    @Test
    @DisplayName("POST /{id}/decommission — 회수 302 redirect")
    void decommission_redirects() throws Exception {
        UUID id = UUID.randomUUID();

        mvc.perform(post("/provisioning/server/{id}/decommission", id))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/provisioning/server/" + id));
    }

    // ==== 400 / 검증 실패 (재렌더) ====================================

    @Test
    @DisplayName("POST /{id}/edit — name 128자 초과(@Size) → 폼 재렌더(200) + name 필드 에러")
    void edit_sizeViolation_rerenders() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));

        mvc.perform(post("/provisioning/server/{id}/edit", id)
                        .param("name", "a".repeat(129)))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/server-detail"))
                .andExpect(model().attributeHasFieldErrors("updateForm", "name"));
    }

    @Test
    @DisplayName("POST /{id}/edit — 이름 중복 → 폼 재렌더(200) + name 필드 에러 (예외 아님)")
    void edit_duplicateName_rerenders() throws Exception {
        UUID id = UUID.randomUUID();
        given(commandService.isNameTakenByOther(eq(id), eq("dup"))).willReturn(true);
        given(queryService.findDetail(id)).willReturn(detail(id));

        mvc.perform(post("/provisioning/server/{id}/edit", id)
                        .param("name", "dup"))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/server-detail"))
                .andExpect(model().attributeHasFieldErrors("updateForm", "name"));
    }

    @Test
    @DisplayName("POST /{id}/edit — 사내 시리얼 중복 → 폼 재렌더(200) + serialNumber 필드 에러")
    void edit_duplicateSerial_rerenders() throws Exception {
        UUID id = UUID.randomUUID();
        given(commandService.isSerialTakenByOther(eq(id), eq("S1"))).willReturn(true);
        given(queryService.findDetail(id)).willReturn(detail(id));

        mvc.perform(post("/provisioning/server/{id}/edit", id)
                        .param("serialNumber", "S1"))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/server-detail"))
                .andExpect(model().attributeHasFieldErrors("updateForm", "serialNumber"));
    }

    // ==== 404 ========================================================

    @Test
    @DisplayName("GET /provisioning/server/{id} — 없는 id → GuestServerNotFound 404 (advice)")
    void detail_notFound_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        willThrow(new GuestServerNotFoundException(id)).given(queryService).findDetail(id);

        mvc.perform(get("/provisioning/server/{id}", id).accept(org.springframework.http.MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
    }

    // ==== E1.5 — 전원 제어 카드 ==========================================

    @Test
    @DisplayName("상세 — BMC 검출 게스트: 전원 카드에 버튼 4 종 · confirm 모달 골격 · server-power.js 적재 (E1.5)")
    void detail_rendersPowerCardWhenBmcDetected() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailWithBmc(id));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"powerControlSection\"")))
                .andExpect(content().string(containsString("data-bmc-detected=\"true\"")))
                .andExpect(content().string(containsString("data-power-blocked=\"false\"")))
                .andExpect(content().string(containsString("data-power-query-blocked=\"false\"")))
                .andExpect(content().string(not(containsString("id=\"powerRefreshBtn\" disabled"))))
                .andExpect(content().string(containsString("data-power-reset=\"ON\"")))
                .andExpect(content().string(containsString("data-power-reset=\"FORCE_OFF\"")))
                .andExpect(content().string(containsString("data-power-reset=\"FORCE_RESTART\"")))
                .andExpect(content().string(containsString("data-power-reset=\"GRACEFUL_SHUTDOWN\"")))
                // PowerCycle 은 화면 미노출(OQ1 — API 전용 폴백)
                .andExpect(content().string(not(containsString("POWER_CYCLE"))))
                .andExpect(content().string(containsString("id=\"powerConfirmModal\"")))
                .andExpect(content().string(containsString("server-power.js")));
    }

    @Test
    @DisplayName("상세 — BMC 는 있는데 보드 시리얼이 없는 실패 서버: 전원 버튼 넷이 막히고 사유가 보이며 [재시도 후 전원 켜기] 가 없다")
    void detail_bmcWithoutBoardSerial_blocksPowerAndHidesRetryBoot() throws Exception {
        UUID id = UUID.randomUUID();
        LocalDateTime failedAt = LocalDateTime.of(2026, 12, 17, 10, 0, 0);
        String reason = "보드 시리얼이 없어 BMC 신원을 확인할 수 없습니다.";
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", reason, "memo",
                GuestServerStatus.FAILED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", null,
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null,
                        com.example.serverprovision.execution.vo.IpAddressVO.of("10.1.1.3"), null, null, null),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.OS_INSTALLING, failedAt, failedAt.minusHours(1),
                        failedAt, com.example.serverprovision.execution.enums.ProvisioningPhaseStep.OS_INSTALLING, null,
                        false, false, true, false, false),
                null, null, null, null, null, List.of(), List.of()));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("data-power-blocked=\"true\"")
                .contains("data-power-query-blocked=\"true\"")
                .contains("id=\"powerRefreshBtn\" disabled=\"disabled\"")
                .contains("data-power-reset=\"ON\" disabled=\"disabled\"")
                .contains("data-power-reset=\"FORCE_OFF\" disabled=\"disabled\"")
                .contains("data-power-reset=\"FORCE_RESTART\" disabled=\"disabled\"")
                .contains("data-power-reset=\"GRACEFUL_SHUTDOWN\" disabled=\"disabled\"")
                .contains(reason)
                .contains("/provisioning/server/" + id + "/retry\"")
                .doesNotContain("/retry-boot\"");
    }

    @Test
    @DisplayName("상세 — 보드 시리얼이 없는 회수 서버: 전원 사유(회수)와 상태 조회가 막힌 사유를 둘 다 보인다")
    void detail_decommissionedWithoutBoardSerial_showsBothReasons() throws Exception {
        UUID id = UUID.randomUUID();
        String decommissioned = "회수된 서버는 전원을 조작할 수 없습니다.";
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "old-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", decommissioned, "memo",
                GuestServerStatus.DECOMMISSIONED, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", null,
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null,
                        com.example.serverprovision.execution.vo.IpAddressVO.of("10.1.1.3"), null, null, null),
                List.of(), null, null, null, null, null, null, List.of(), List.of()));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("id=\"powerRefreshBtn\" disabled=\"disabled\"")
                .contains(decommissioned)
                .contains("보드 시리얼이 없어 BMC 신원을 확인할 수 없습니다.");
    }

    @Test
    @DisplayName("상세 — 보드 시리얼이 있는 회수 서버: 상태 조회는 눌리고 조회 사유 줄은 없다")
    void detail_decommissionedWithBoardSerial_keepsStateQuery() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "old-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc",
                "회수된 서버는 전원을 조작할 수 없습니다.", "memo",
                GuestServerStatus.DECOMMISSIONED, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null,
                        com.example.serverprovision.execution.vo.IpAddressVO.of("10.1.1.3"), null, null, null),
                List.of(), null, null, null, null, null, null, List.of(), List.of()));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("data-power-query-blocked=\"false\"")
                .contains("data-power-reset=\"ON\" disabled=\"disabled\"")
                .doesNotContain("id=\"powerRefreshBtn\" disabled")
                .doesNotContain("보드 시리얼이 없어");
    }

    @Test
    @DisplayName("상세 — 회수된 서버: 영구 삭제 폼이 '회수와 삭제' 판의 실시간 영역 안에 그려진다(HF68)")
    void detail_decommissioned_purgeFormInsideLiveArea() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "old-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc",
                "회수된 서버는 전원을 조작할 수 없습니다.", "memo",
                GuestServerStatus.DECOMMISSIONED, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null,
                        com.example.serverprovision.execution.vo.IpAddressVO.of("10.1.1.3"), null, null, null),
                List.of(), null, null, null, null, null, null, List.of(), List.of()));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        int area = html.indexOf(DECOMMISSION_LIVE_AREA);
        int purgeForm = html.indexOf("data-confirm-server-purge");
        org.assertj.core.api.Assertions.assertThat(area).isNotNegative();
        org.assertj.core.api.Assertions.assertThat(purgeForm).isGreaterThan(area);
        // 영역을 여는 태그부터 폼까지 닫히지 않은 div 가 남아 있어야 폼이 영역 안이다
        String upToForm = html.substring(area, purgeForm);
        org.assertj.core.api.Assertions.assertThat(occurrences(upToForm, "<div"))
                .isGreaterThan(occurrences(upToForm, "</div>"));
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("이미 회수된 서버입니다.")
                .doesNotContain("class=\"n-lifecycle-block\" data-live=");
    }

    @Test
    @DisplayName("상세 — 회수되지 않은 서버: 실시간 영역은 있고 영구 삭제 폼은 없다(UI 1 차 차단, HF68)")
    void detail_notDecommissioned_liveAreaWithoutPurgeForm() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains(DECOMMISSION_LIVE_AREA)
                .contains("data-confirm-decommission")
                .doesNotContain("data-confirm-server-purge");
    }

    private static final String DECOMMISSION_LIVE_AREA = "<div class=\"n-card-body\" data-live=\"decommission\">";

    private static int occurrences(String text, String token) {
        return text.split(java.util.regex.Pattern.quote(token), -1).length - 1;
    }

    @Test
    @DisplayName("상세 — BMC 미검출 게스트: 버튼 없이 이유 문구만 (UI 1 차 차단, E1.5)")
    void detail_rendersPowerNoticeWhenBmcMissing() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id)); // 기존 fixture — bmcIp null

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-bmc-detected=\"false\"")))
                .andExpect(content().string(containsString("BMC 미검출: 원격 전원 제어를 쓸 수 없습니다")))
                .andExpect(content().string(not(containsString("data-power-reset="))));
    }

    /**
     * E3-3 CP5 F-2 — 선택 가능한 정의서가 0 이어도 상세는 중립 문구와 함께 picker 를 여는 버튼을 그린다.
     * 잠긴 사유는 정의서마다 다르고(보드 불일치 · 레지스트리 드리프트) picker 의 잠김 행이 정확한 문장을
     * 들고 있으므로, 상세가 "모두 다른 메인보드를 요구" 라고 단정하면 거짓이 된다.
     */
    // ==== HF44 — 펌웨어 단계 실패의 재시도 표시 ==================================

    /** 펌웨어 업데이트 단계에서 실패한 서버. 막는 사유가 없으면 재시도할 수 있다. */
    private GuestServerDetailResponse detailFailedInFirmware(UUID id, com.example.serverprovision.execution.enums.RetryBlock block) {
        LocalDateTime at = LocalDateTime.now();
        return new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.REGISTERED, null, at, at,
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, List.of()),
                List.of(),
                new GuestServerDetailResponse.Progress(
                        ProvisioningPhase.FIRMWARE_UPDATING, at, at, at,
                        com.example.serverprovision.execution.enums.ProvisioningPhaseStep.BIOS_UPDATING, null,
                        false, false, block == null, block, false, false, com.example.serverprovision.execution.enums.GuestSilence.NOT_EXPECTED),
                null, null, null, null, null, List.of(), List.of());
    }

    @Test
    @DisplayName("HF44 상세 렌더: 굽지 못한 실패는 경보 띠와 안내 줄이 굽지 못했다고 말하고 재시도 버튼이 막혀 있다")
    void detail_firmwareNotFlashed_showsItsOwnSentences() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(
                detailFailedInFirmware(id, com.example.serverprovision.execution.enums.RetryBlock.FIRMWARE_NOT_FLASHED));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "펌웨어를 굽지 못한 채 실패한 서버는 다시 시도해도 그 펌웨어를 굽지 않습니다. 서버를 회수한 뒤 다시 투입해야 합니다.")))
                // R21-2 OQ1 — 막힌 사실은 경보 띠 한 번만 말한다. 동작 줄 아래 곁 안내 줄은 두지 않는다
                .andExpect(content().string(not(containsString("펌웨어를 굽지 못한 실패는 재시도할 수 없습니다."))))
                .andExpect(content().string(not(containsString("펌웨어를 쓰는 도중 실패한 서버는"))))
                .andExpect(content().string(not(containsString("/retry\""))));
    }

    @Test
    @DisplayName("HF44 상세 렌더: 굽다가 난 실패의 문장은 종전 그대로다")
    void detail_firmwareFlashUncertain_keepsItsSentence() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(
                detailFailedInFirmware(id, com.example.serverprovision.execution.enums.RetryBlock.FIRMWARE_FLASH));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("펌웨어를 쓰는 도중 실패한 서버는 원인을 확인하기 전에 다시 시도할 수 없습니다.")))
                .andExpect(content().string(not(containsString("펌웨어를 굽지 못한"))));
    }

    @Test
    @DisplayName("HF44 상세 렌더: 이어 갈 수 있는 펌웨어 실패에는 재시도 폼이 열리고 차단 문장이 없다")
    void detail_firmwareResumable_offersRetry() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detailFailedInFirmware(id, null));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/provisioning/server/" + id + "/retry\"")))
                .andExpect(content().string(not(containsString("다시 시도할 수 없습니다"))))
                .andExpect(content().string(not(containsString("재시도할 수 없습니다."))));
    }

    @Test
    @DisplayName("GET /provisioning/server/{id} — 선택 가능 정의서 0 이어도 중립 문구 + 여는 버튼 (E3-3 F-2)")
    void detail_noSelectable_stillOpensPickerWithNeutralCopy() throws Exception {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(detail(id));
        given(settingQueryService.findAssignable()).willReturn(List.of(
                new SettingSummaryResponse(1L, "md72-standard",
                        List.of(SettingProcessType.BASIC_SETTING), false, true, false, LocalDateTime.now())));
        given(assignmentQueryService.assignmentForm(any(UUID.class), anyList()))
                .willAnswer(invocation -> new AssignmentFormResponse(null,
                        invocation.<java.util.List<SettingSummaryResponse>>getArgument(1).stream()
                                .map(summary -> new DefinitionOptionResponse(summary,
                                        "BIOS 템플릿 'T' 의 값이 보드 레지스트리(F44)와 어긋납니다: Whitley0000", null))
                                .toList()));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"openAssignPicker\"")))
                .andExpect(content().string(containsString("잠긴 사유는 정의서 목록에서 확인할 수 있습니다")))
                .andExpect(content().string(not(containsString("모두 다른 메인보드를 요구합니다"))));
    }

    // ==== S25-4 — 펌웨어 갱신 계획의 BIOS 설정 사유와, 끝난 단계에는 계획을 그리지 않는 것 ====

    private static final String BIOS_SETTING_BLOCK =
            "BIOS 세팅 템플릿(표준 BIOS)이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";

    /** 펌웨어 업데이트와 펌웨어 설정이 계획에 든 서버. 커서 단계, 개시 여부, 대기 여부를 정한다. */
    private GuestServerDetailResponse detailWithBlockedFirmwarePlan(UUID id, ProvisioningPhase cursor, boolean started,
                                                                   boolean holding) {
        given(assignmentQueryService.plannedPhasesOf(id)).willReturn(new AssignmentPlanResponse(true, "표준 정의서",
                started ? com.example.serverprovision.provisioning.assignment.enums.AssignmentState.ACTIVE_CONSUMED
                        : com.example.serverprovision.provisioning.assignment.enums.AssignmentState.ACTIVE_UNCONSUMED,
                null, null,
                List.of(ProvisioningPhase.DIAGNOSE_LINUX, ProvisioningPhase.FIRMWARE_UPDATING, ProvisioningPhase.FIRMWARE_SETTING)));
        var plan = new GuestServerDetailResponse.FirmwarePlan(
                com.example.serverprovision.execution.engine.phase.ReadinessGrade.BLOCKED,
                new GuestServerDetailResponse.FirmwarePlan.Axis(false, null, "BIOS: " + BIOS_SETTING_BLOCK),
                new GuestServerDetailResponse.FirmwarePlan.Axis(true, "13.06.27", "BMC 13.06.27 적용 예정"),
                holding, holding ? 2879L : 0L);
        return new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.REGISTERED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, List.of()),
                List.of(),
                new GuestServerDetailResponse.Progress(cursor, LocalDateTime.now(), started ? LocalDateTime.now() : null,
                        null, null, null, !started, started, false, false, false),
                plan, null, null, null,
                null,
                List.of(),
                List.of());
    }

    @Test
    @DisplayName("S25-4 — 대기 중인 서버의 상세는 경보 띠와 함께 갱신 계획의 BIOS 줄에 사유 문장을 보인다")
    void detail_holdingServerShowsBiosSettingBlockOnPlan() throws Exception {
        UUID id = UUID.randomUUID();
        GuestServerDetailResponse detail = detailWithBlockedFirmwarePlan(id, ProvisioningPhase.FIRMWARE_UPDATING, true, true);
        given(queryService.findDetail(id)).willReturn(detail);

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("펌웨어 자원 대기")))
                .andExpect(content().string(containsString("남은 시간 47시간 59분")))
                .andExpect(content().string(containsString("펌웨어 갱신 계획")))
                .andExpect(content().string(containsString("BIOS: " + BIOS_SETTING_BLOCK)))
                .andExpect(content().string(containsString("BMC 13.06.27 적용 예정")));
    }

    @Test
    @DisplayName("S25-4 — 개시 전 서버의 갱신 계획도 같은 사유 문장을 보인다(개시 버튼의 사유와 같은 판정이다)")
    void detail_unstartedServerShowsBiosSettingBlockOnPlan() throws Exception {
        UUID id = UUID.randomUUID();
        GuestServerDetailResponse detail = detailWithBlockedFirmwarePlan(id, ProvisioningPhase.DIAGNOSE_LINUX, false, false);
        given(queryService.findDetail(id)).willReturn(detail);

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("BIOS: " + BIOS_SETTING_BLOCK)))
                .andExpect(content().string(not(containsString("펌웨어 자원 대기"))));
    }

    @Test
    @DisplayName("S25-4 — 펌웨어 업데이트 단계를 마친 서버의 상세에는 갱신 계획을 그리지 않는다")
    void detail_firmwarePlanHiddenAfterPhaseDone() throws Exception {
        UUID id = UUID.randomUUID();
        GuestServerDetailResponse detail = detailWithBlockedFirmwarePlan(id, ProvisioningPhase.FIRMWARE_SETTING, true, false);
        given(queryService.findDetail(id)).willReturn(detail);

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("펌웨어 갱신 계획"))))
                .andExpect(content().string(not(containsString(BIOS_SETTING_BLOCK))));
    }

    // ==== HF48-1 — 굽기 구간의 시한이 있는 대기와 BMC 접촉 표시 ==================

    private static final LocalDateTime FLASH_NOW = LocalDateTime.of(2026, 12, 13, 14, 4);

    /** 펌웨어 업데이트 단계에 있는 서버. 굽기 판의 값과, 착수 전이라 수동 실패 전환이 열렸는지를 정한다. */
    private GuestServerDetailResponse detailWithFirmwareFlash(UUID id, GuestServerDetailResponse.FirmwareFlash flash,
                                                              boolean beforeStart) {
        given(assignmentQueryService.plannedPhasesOf(id)).willReturn(new AssignmentPlanResponse(true, "표준 정의서",
                com.example.serverprovision.provisioning.assignment.enums.AssignmentState.ACTIVE_CONSUMED, null, null,
                List.of(ProvisioningPhase.DIAGNOSE_LINUX, ProvisioningPhase.FIRMWARE_UPDATING)));
        return new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.REGISTERED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, List.of()),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.FIRMWARE_UPDATING, LocalDateTime.now(),
                        LocalDateTime.now(), null, null, null, false, beforeStart, false, false, !beforeStart),
                null, flash, null, null,
                null,
                List.of(),
                List.of());
    }

    private static GuestServerDetailResponse.FlashWait firstContactWait() {
        return GuestServerDetailResponse.FlashWait.of(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.BMC_FIRST_CONTACT,
                FLASH_NOW.plusMinutes(3), FLASH_NOW);
    }

    private static GuestServerDetailResponse.FirmwareFlash waitingFlash(GuestServerDetailResponse.BmcContactView contact,
                                                                        boolean serialMissing) {
        return new GuestServerDetailResponse.FirmwareFlash(true, List.of(
                new GuestServerDetailResponse.AxisFlash("BIOS", com.example.serverprovision.execution.engine.firmware.AxisFlashState.PENDING, null, null),
                new GuestServerDetailResponse.AxisFlash("BMC", com.example.serverprovision.execution.engine.firmware.AxisFlashState.PENDING, null, null)),
                "BMC 신원을 확인하는 중", firstContactWait(), contact, serialMissing, null, false);
    }

    @Test
    @DisplayName("HF48-1 화면: BMC 에 계속 닿지 못하면 맨 위에 경고 띠가 뜨고 다시 시도 중이라는 사실과 시한을 함께 알린다")
    void detail_bmcContactWarningShowsBand() throws Exception {
        UUID id = UUID.randomUUID();
        var contact = new GuestServerDetailResponse.BmcContactView(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.WARNING,
                null, FLASH_NOW.minusMinutes(2), false);
        GuestServerDetailResponse flashDetail1 = detailWithFirmwareFlash(id, waitingFlash(contact, false), true);
        given(queryService.findDetail(id)).willReturn(flashDetail1);

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("BMC 연결 확인 필요")))
                .andExpect(content().string(containsString("BMC 에 지속적으로 닿지 못했습니다. 연결 상태 확인이 필요합니다.")))
                .andExpect(content().string(containsString("BMC 에 14:02 부터 닿지 못해 다시 시도하고 있습니다.")))
                .andExpect(content().string(containsString("시한이 지나면 실패로 바뀝니다. 남은 시간 3분(14:07 까지)")))
                .andExpect(content().string(containsString("BMC 신원을 확인하는 중")))
                // 주석이 아니라 버튼 마크업으로 본다. 착수 전 대기에서는 그만둘 수 있어야 한다.
                .andExpect(content().string(containsString(">수동 실패 전환</button>")))
                .andExpect(content().string(containsString("/provisioning/server/" + id + "/mark-failed")))
                .andExpect(content().string(containsString("<a href=\"#overview\">다음 행동 보기</a>")));
    }

    @Test
    @DisplayName("HF48-1 화면: 문턱 전의 다시 시도는 띠로 올리지 않고 굽기 판 안의 한 줄로 보인다. 남은 시간은 구간 문구 뒤에 붙는다")
    void detail_bmcContactRetryingStaysInThePanel() throws Exception {
        UUID id = UUID.randomUUID();
        var contact = new GuestServerDetailResponse.BmcContactView(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.RETRYING,
                null, FLASH_NOW.minusMinutes(2), false);
        GuestServerDetailResponse flashDetail2 = detailWithFirmwareFlash(id, waitingFlash(contact, false), true);
        given(queryService.findDetail(id)).willReturn(flashDetail2);

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("BMC 연결 확인 필요"))))
                .andExpect(content().string(containsString("BMC 에 14:02 부터 닿지 못해 다시 시도하고 있습니다.")))
                .andExpect(content().string(containsString(", 남은 시간 3분(14:07 까지)")));
    }

    @Test
    @DisplayName("HF59 화면: BMC 를 구운 뒤 재기동하는 동안이면 접촉 한 줄이 그 까닭을 말하고 단절 문장을 쓰지 않는다")
    void detail_bmcRebootingAfterFlashSaysWhy() throws Exception {
        UUID id = UUID.randomUUID();
        var rebooting = new GuestServerDetailResponse.BmcContactView(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.RETRYING,
                FLASH_NOW.minusMinutes(3), FLASH_NOW.minusMinutes(2), true);
        GuestServerDetailResponse rebootingDetail = detailWithFirmwareFlash(id, waitingFlash(rebooting, false), true);
        given(queryService.findDetail(id)).willReturn(rebootingDetail);

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("BMC 를 구운 뒤 재기동하는 중이라 닿지 않습니다. 다시 시도하고 있습니다.")))
                .andExpect(content().string(not(containsString("닿지 못해 다시 시도하고 있습니다."))))
                .andExpect(content().string(not(containsString("BMC 연결 확인 필요"))))
                // 문턱 전이라 경고 색을 달지 않는다.
                .andExpect(content().string(not(containsString("n-firmware-detail n-hint-warn"))));
    }

    @Test
    @DisplayName("HF48-1 화면: 닿고 있으면 접촉 문장이 없고, 보드 시리얼이 없으면 그 띠가 뜬다")
    void detail_reachedShowsNoContactLine_serialMissingShowsBand() throws Exception {
        UUID id = UUID.randomUUID();
        var reached = new GuestServerDetailResponse.BmcContactView(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.REACHED,
                FLASH_NOW.minusSeconds(10), null, false);
        GuestServerDetailResponse flashDetail3 = detailWithFirmwareFlash(id, waitingFlash(reached, false), true);
        given(queryService.findDetail(id)).willReturn(flashDetail3);
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("닿지 못해 다시 시도하고 있습니다."))))
                .andExpect(content().string(not(containsString("BMC 신원 확인 불가"))));

        var unknown = new GuestServerDetailResponse.BmcContactView(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.UNKNOWN, null, null, false);
        GuestServerDetailResponse flashDetail4 = detailWithFirmwareFlash(id, waitingFlash(unknown, true), true);
        given(queryService.findDetail(id)).willReturn(flashDetail4);
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("BMC 신원 확인 불가")))
                .andExpect(content().string(containsString("보드 시리얼이 없어 BMC 신원을 대조할 수 없습니다. 진단을 다시 수집해야 합니다.")));
    }

    @Test
    @DisplayName("HF48-1 화면: 굽는 중 연락이 끊기면 진행률을 마지막으로 읽은 값으로 흐리게 보이고 읽은 시각을 붙인다")
    void detail_flashingContactLostMarksProgressStale() throws Exception {
        UUID id = UUID.randomUUID();
        var lost = new GuestServerDetailResponse.BmcContactView(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.WARNING,
                FLASH_NOW.minusMinutes(3), FLASH_NOW.minusMinutes(2), false);
        var flash = new GuestServerDetailResponse.FirmwareFlash(true, List.of(
                new GuestServerDetailResponse.AxisFlash("BIOS", com.example.serverprovision.execution.engine.firmware.AxisFlashState.RUNNING, "F29", null, 37)),
                "BIOS 굽는 중", GuestServerDetailResponse.FlashWait.of(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.FLASHING,
                        FLASH_NOW.plusMinutes(9), FLASH_NOW), lost, false, null, false);
        GuestServerDetailResponse flashDetail5 = detailWithFirmwareFlash(id, flash, false);
        given(queryService.findDetail(id)).willReturn(flashDetail5);

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("is-stale")))
                .andExpect(content().string(containsString("37%(14:01 기준)")))
                .andExpect(content().string(containsString("BMC 연결 확인 필요")))
                // 굽는 중에는 그만두는 버튼이 없고 회수는 사유와 함께 막혀 있다.
                .andExpect(content().string(not(containsString(">수동 실패 전환</button>"))))
                .andExpect(content().string(containsString("data-tooltip=\"펌웨어를 굽는 중에는 사용할 수 없습니다.\"")))
                // 할 수 있는 조작이 없는 동안에는 띠가 다음 행동으로 잇지 않는다.
                .andExpect(content().string(not(containsString("<a href=\"#overview\">다음 행동 보기</a>"))));
    }

    @Test
    @DisplayName("HF48-1 화면: 시한이 이미 지났으면 띠가 '지나면 실패로 바뀐다' 고 예고하지 않는다")
    void detail_expiredWaitDoesNotForetell() throws Exception {
        UUID id = UUID.randomUUID();
        var contact = new GuestServerDetailResponse.BmcContactView(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.WARNING,
                null, FLASH_NOW.minusMinutes(6), false);
        var flash = new GuestServerDetailResponse.FirmwareFlash(true, List.of(
                new GuestServerDetailResponse.AxisFlash("BIOS", com.example.serverprovision.execution.engine.firmware.AxisFlashState.PENDING, null, null)),
                "BMC 신원을 확인하는 중", GuestServerDetailResponse.FlashWait.of(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.BMC_FIRST_CONTACT,
                        FLASH_NOW.minusMinutes(1), FLASH_NOW), contact, false, null, false);
        GuestServerDetailResponse expired = detailWithFirmwareFlash(id, flash, true);
        given(queryService.findDetail(id)).willReturn(expired);

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("BMC 연결 확인 필요")))
                .andExpect(content().string(not(containsString("시한이 지나면 실패로 바뀝니다."))))
                .andExpect(content().string(containsString(", 시한 경과(14:03)")));
    }

    @Test
    @DisplayName("HF48-1 화면: 펌웨어 업데이트 단계의 실패에는 [재시도 후 전원 켜기] 를 내지 않고 [재시도] 만 낸다")
    void detail_firmwareFailure_hidesRetryPowerOn() throws Exception {
        UUID id = UUID.randomUUID();
        LocalDateTime failedAt = LocalDateTime.of(2026, 12, 13, 14, 0, 0);
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.FAILED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null,
                        com.example.serverprovision.execution.vo.IpAddressVO.of("10.1.1.3"), null, null, null),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.FIRMWARE_UPDATING, failedAt, failedAt.minusHours(1),
                        failedAt, com.example.serverprovision.execution.enums.ProvisioningPhaseStep.BIOS_UPDATING, null,
                        false, false, true, (com.example.serverprovision.execution.enums.RetryBlock) null, false, true, com.example.serverprovision.execution.enums.GuestSilence.NOT_EXPECTED),
                null, null, null, null, null, List.of(), List.of()));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .contains("/provisioning/server/" + id + "/retry\"")
                .doesNotContain("/retry-boot\"")
                // 문구는 화면 위쪽 주석에도 있어 버튼 마크업으로 본다.
                .doesNotContain(">재시도 후 전원 켜기</button>");
    }

    /** 착수 전 대기에서 게스트가 조용한 서버. 조작은 열려 있고(굽는 중이 아니다) 침묵은 설계다. */
    private GuestServerDetailResponse silentBeforeStart(UUID id, com.example.serverprovision.execution.enums.GuestSilence guestSilence) {
        LocalDateTime at = LocalDateTime.now();
        return new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.REGISTERED, null, at, at,
                new GuestServerDetailResponse.Contact(at.minusMinutes(5), 300, false, 0),
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, List.of()),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.FIRMWARE_UPDATING, at, at, null, null, null,
                        false, true, false, (com.example.serverprovision.execution.enums.RetryBlock) null, false, false,
                        guestSilence),
                null, null, null, null, null, List.of(), List.of());
    }

    @Test
    @DisplayName("HF48-1 화면: 착수 전 대기에서 조용한 서버의 연결 표지는 '연결 단절' 이 아니라 '집행 중' 이다. 조작은 열려 있다")
    void detail_silentBeforeStartShowsRunningBadgeNotDisconnected() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentQueryService.plannedPhasesOf(id)).willReturn(new AssignmentPlanResponse(true, "표준 정의서",
                com.example.serverprovision.provisioning.assignment.enums.AssignmentState.ACTIVE_CONSUMED, null, null,
                List.of(ProvisioningPhase.DIAGNOSE_LINUX, ProvisioningPhase.FIRMWARE_UPDATING)));
        given(queryService.findDetail(id)).willReturn(silentBeforeStart(id, com.example.serverprovision.execution.enums.GuestSilence.WORKER_DRIVING));

        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("n-badge-blue\">집행 중</span>")))
                .andExpect(content().string(not(containsString("연결 단절("))))
                .andExpect(content().string(containsString(">수동 실패 전환</button>")));

        given(queryService.findDetail(id)).willReturn(silentBeforeStart(id, com.example.serverprovision.execution.enums.GuestSilence.NOT_EXPECTED));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("연결 단절(")));
    }

    @Test
    @DisplayName("HF48-2 화면: 펌웨어 자원 대기 중에 조용한 서버의 연결 표지는 주황 '자원 대기' 이고 머리 띠에는 내지 않는다")
    void detail_silentHoldingShowsHoldingBadgeOnlyInOverview() throws Exception {
        UUID id = UUID.randomUUID();
        given(assignmentQueryService.plannedPhasesOf(id)).willReturn(new AssignmentPlanResponse(true, "표준 정의서",
                com.example.serverprovision.provisioning.assignment.enums.AssignmentState.ACTIVE_CONSUMED, null, null,
                List.of(ProvisioningPhase.DIAGNOSE_LINUX, ProvisioningPhase.FIRMWARE_UPDATING)));
        given(queryService.findDetail(id)).willReturn(silentBeforeStart(id, com.example.serverprovision.execution.enums.GuestSilence.HOLDING));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());
        org.assertj.core.api.Assertions.assertThat(html)
                .containsOnlyOnce("n-badge n-badge-orange\">자원 대기</span>")   // 개요의 연결 행 하나. 머리 띠에는 없다
                .doesNotContain("연결 단절(")
                .doesNotContain(">집행 중</span>");
    }

    @Test
    @DisplayName("HF48-3 상세: 펌웨어 업데이트 단계의 사건 줄은 첫 칸이 사건 이름이고 상태 칸이 '-' 다. 실패 지점의 이름을 보이는 세 자리도 그 실패 줄과 같은 이름을 쓴다")
    void detail_firmwareEventRows_andFailurePointName() throws Exception {
        UUID id = UUID.randomUUID();
        LocalDateTime failedAt = LocalDateTime.of(2026, 12, 13, 17, 30, 0);
        var bmcStep = com.example.serverprovision.execution.enums.ProvisioningPhaseStep.BMC_UPDATING;
        var succeeded = com.example.serverprovision.execution.enums.ProvisioningStatus.SUCCEEDED;
        var failed = com.example.serverprovision.execution.enums.ProvisioningStatus.FAILED;
        List<GuestServerDetailResponse.Step> steps = List.of(
                new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING,
                        com.example.serverprovision.execution.enums.ProvisioningPhaseStep.BIOS_UPDATING, succeeded,
                        failedAt.minusMinutes(30), failedAt.minusMinutes(30), "전원을 껐습니다. 굽는 동안 꺼진 채로 둡니다", "전원 차단"),
                new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING, bmcStep, succeeded,
                        failedAt.minusMinutes(29), failedAt.minusMinutes(22), "굽기 완료"),
                new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING, bmcStep, succeeded,
                        failedAt.minusMinutes(20), failedAt.minusMinutes(20), "전원을 켰습니다.", "전원 투입"),
                new GuestServerDetailResponse.Step(ProvisioningPhase.FIRMWARE_UPDATING, bmcStep, failed,
                        failedAt, failedAt, "전원을 켠 뒤 시한 안에 서버가 돌아오지 않았습니다.", "서버 복귀"));
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.FAILED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, null),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.FIRMWARE_UPDATING, failedAt, failedAt.minusHours(1),
                        failedAt, bmcStep, null, false, false, true, false, false),
                null, null, null, null, null, List.of(), steps));

        String html = normalized(mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andReturn());

        org.assertj.core.api.Assertions.assertThat(html)
                // 세부 단계 표와 전체 이력 표: 사건 줄의 첫 칸은 사건 이름, 상태 칸은 '-'
                .contains("<td>전원 차단</td> <td> <span class=\"n-muted\">-</span> </td>")
                .contains("<td>전원 투입</td> <td> <span class=\"n-muted\">-</span> </td>")
                // 굽기 기록은 종전대로 단계 이름과 상태 배지
                .contains("<td>BMC 굽기</td> <td> <span class=\"n-badge n-badge-teal\">")
                // 실패로 닫힌 사건은 닫힌 대기의 이름과 실패 배지
                .contains("<td>서버 복귀</td> <td> <span class=\"n-badge n-badge-red\">")
                // 실패 지점의 이름: 진행 경로와 단계 패널의 실패 띠, 개요의 실패 행
                .contains("서버 복귀 실패")
                .contains("<span>서버 복귀</span>")
                .doesNotContain("BMC 굽기 실패");
    }
}
