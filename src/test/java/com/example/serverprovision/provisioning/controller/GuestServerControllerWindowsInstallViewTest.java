package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.support.FixedClockTestConfig;
import org.springframework.context.annotation.Import;
import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import com.example.serverprovision.execution.enums.DiscoveryStage;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.service.GuestServerCommandService;
import com.example.serverprovision.execution.service.GuestServerQueryService;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentFormResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentPlanResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.DefinitionOptionResponse;
import com.example.serverprovision.provisioning.assignment.service.AssignmentCommandService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentQueryService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentStartService;
import com.example.serverprovision.provisioning.assignment.service.ProvisioningStartBlocks;
import com.example.serverprovision.provisioning.assignment.service.StartBlockVerdict;
import com.example.serverprovision.provisioning.group.service.GuestServerGroupQueryService;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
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
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E4-1-a-3 CP4 — 게스트 상세의 "Windows 설치" 카드 렌더(R5). 응답 record 의 상태 다섯(서빙 전 · 설치 중 · 시한 만료 ·
 * 실패 · 결손 대기)이 화면 문구로 옮겨지는지, 창 밖이면 카드가 없는지.
 */
@Import(FixedClockTestConfig.class)
@WebMvcTest(controllers = GuestServerController.class)
class GuestServerControllerWindowsInstallViewTest {

    private static final String IMAGE = "Windows Server 2025 SERVERSTANDARD";
    private static final String DISPLAY = "Windows Server 2025 Standard (데스크톱 환경)";

    @Autowired MockMvc mvc;
    @MockitoBean GuestServerQueryService queryService;
    @MockitoBean com.example.serverprovision.global.redfish.RedfishPowerService redfishPowerService;   // HF15-1 — [재시도 후 네트워크 부팅]
    @MockitoBean GuestServerCommandService commandService;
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
    @MockitoBean GuestServerGroupQueryService groupQueryService;
    @MockitoBean com.example.serverprovision.execution.service.GuestServerLookupService lookupService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @BeforeEach
    void stubAssignment() {
        given(assignmentQueryService.plannedPhasesOf(any(UUID.class))).willReturn(AssignmentPlanResponse.unassigned());
        given(assignmentQueryService.assignmentForm(any(UUID.class), anyList()))
                .willAnswer(invocation -> new AssignmentFormResponse(null,
                        invocation.<List<SettingSummaryResponse>>getArgument(1).stream()
                                .map(summary -> new DefinitionOptionResponse(summary, null, null))
                                .toList()));
    }

    private UUID detailWith(GuestServerDetailResponse.OsInstall card) {
        UUID id = UUID.randomUUID();
        given(queryService.findDetail(id)).willReturn(new GuestServerDetailResponse(
                id, "web-01", "RE2108", "RE2108X", UUID.randomUUID(), "464331aabbcc", null, "memo",
                GuestServerStatus.REGISTERED, null, LocalDateTime.now(), LocalDateTime.now(),
                null,
                new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", "GB-001",
                        DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null, null, null, null, List.of()),
                List.of(),
                new GuestServerDetailResponse.Progress(ProvisioningPhase.OS_INSTALLING, LocalDateTime.now(),
                        LocalDateTime.now(), null, null, null, false, true, false, false, false),
                null, null, null,
                card,
                null, List.of(), List.of()));
        return id;
    }

    private static GuestServerDetailResponse.OsInstall card(ReadinessGrade grade, List<String> notes, LocalDateTime servedAt,
                                                                 int reentries, Long remaining, String failedReason,
                                                                 boolean holding, long holdRemaining) {
        return new GuestServerDetailResponse.OsInstall("Windows 계열", grade, notes, servedAt, reentries, 5, remaining, failedReason, null, holding, holdRemaining, null, false, null,
                new GuestServerDetailResponse.WindowsInstall(IMAGE, DISPLAY, null, null, 0, 0, List.of(), null, null, null, null, java.util.List.of(), java.util.List.of(), java.util.List.of(), List.of()));
    }

    @Test
    @DisplayName("서빙 전 · READY — 제목 · 표시명(이미지) · '문제 없음' · '서빙 전' 안내")
    void beforeServing() throws Exception {
        UUID id = detailWith(card(ReadinessGrade.READY, List.of(), null, 0, null, null, false, 0));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Windows 설치")))
                .andExpect(content().string(containsString(DISPLAY + " (" + IMAGE + ")")))
                .andExpect(content().string(containsString("정상")))
                .andExpect(content().string(containsString("설치 전")));
    }

    @Test
    @DisplayName("설치 중 — 서빙 시각 · 재진입 2/5 · 잔여 42분 · 완료 보고 미수신 안내")
    void running() throws Exception {
        LocalDateTime served = LocalDateTime.of(2026, 9, 3, 13, 5, 9);
        UUID id = detailWith(card(ReadinessGrade.READY, List.of(), served, 2, 42L, null, false, 0));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("설치 중")))
                .andExpect(content().string(containsString("설치 파일 전달 2026-09-03 13:05:09, 재부팅 2/5회, 남은 시간 42분")))
                .andExpect(content().string(not(containsString("첫 로그온 스크립트가 완료를 보고합니다"))))
                .andExpect(content().string(not(containsString("설치가 시한을 넘겼습니다"))))
                .andExpect(content().string(not(containsString("다음 부팅에서 설치를 시작할 수 있습니다"))));   // CP5 O-2 — 서빙 뒤 시제
    }

    @Test
    @DisplayName("시한 만료(잔여 0) — 재진입이 없으면 운영자 실패 전환을 안내한다(D-8 공백)")
    void expiredWithoutReentry() throws Exception {
        UUID id = detailWith(card(ReadinessGrade.READY, List.of(), LocalDateTime.now().minusHours(2), 0, 0L, null, false, 0));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("설치가 시한을 넘겼습니다")))
                .andExpect(content().string(containsString("유예 시간이 지난 뒤 실패로 처리됩니다")));
    }

    @Test
    @DisplayName("실패 — 사유 코드와 사유별 안내(REPXE_LOOP → 부팅 순서 · 로그 확인)")
    void failed() throws Exception {
        UUID id = detailWith(card(ReadinessGrade.READY, List.of(), null, 0, null, "REPXE_LOOP", false, 0));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("실패, REPXE_LOOP"))))   // S22-3 SD-349 — 사유 코드는 보이지 않는다
                .andExpect(content().string(containsString("재부팅이 상한을 넘겨 반복됐습니다")));
    }

    @Test
    @DisplayName("결손 대기 — BLOCKED 사유 목록(어디를 고칠지) + 남은 시간")
    void holding() throws Exception {
        UUID id = detailWith(card(ReadinessGrade.BLOCKED,
                List.of("install.wim 미배치: 대시보드 Windows 설치 소스 영역", "제품 키 ServerStandard 미설정: 환경변수"),
                null, 0, null, null, true, 100));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("install.wim 미배치: 대시보드 Windows 설치 소스 영역")))   // S22-3 — 사유는 한 줄에 하나씩
                .andExpect(content().string(containsString("제품 키 ServerStandard 미설정: 환경변수")))
                .andExpect(content().string(containsString("시한 안에 자원을 되살리면 자동으로 다시 진행합니다.")))
                .andExpect(content().string(containsString("남은 시간 1시간 40분")));
    }

    @Test
    @DisplayName("창 밖 — 카드 자체가 없다")
    void noCard() throws Exception {
        UUID id = detailWith(null);
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("정의서가 고른 설치 이미지를"))));
    }

    @Test
    @DisplayName("CP5 F-1 — 운영자 수동 실패(OPERATOR) 사유는 재시도 안내 문구, 준비도는 '문제 없음' 만")
    void failedByOperator() throws Exception {
        UUID id = detailWith(card(ReadinessGrade.READY, List.of(), null, 0, null, "OPERATOR", false, 0));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("실패, OPERATOR"))))
                .andExpect(content().string(containsString("운영자가 수동으로 실패 전환했습니다")))
                .andExpect(content().string(not(containsString("다음 부팅에서 설치를 시작할 수 있습니다"))));
    }

    @Test
    @DisplayName("교차 검증 CV-2 (라) — 문구가 정해지지 않은 사유(SUPERSEDED)는 일반 문구이고 운영자 전환 문구로 떨어지지 않는다")
    void failedWithoutDedicatedCopy_genericMessage() throws Exception {
        UUID id = detailWith(card(ReadinessGrade.READY, List.of(), null, 0, null, "SUPERSEDED", false, 0));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("원인을 확인한 뒤 재시도해야 합니다.")))
                .andExpect(content().string(not(containsString("운영자가 수동으로 실패 전환했습니다"))))
                .andExpect(content().string(not(containsString("SUPERSEDED"))));
    }

    private static GuestServerDetailResponse.OsInstall completedCard(int problems, List<String> devices,
                                                                          boolean terminal, ProvisioningPhase next) {
        return completedCard(problems, devices, terminal, next, List.of());
    }

    private static GuestServerDetailResponse.OsInstall completedCard(int problems, List<String> devices,
                                                                          boolean terminal, ProvisioningPhase next,
                                                                          List<String> failedInfs) {
        return new GuestServerDetailResponse.OsInstall("Windows 계열", ReadinessGrade.READY, List.of(), LocalDateTime.of(2026, 9, 3, 13, 5, 9), 1, 5, null, null, null, false, 0, LocalDateTime.of(2026, 9, 3, 13, 21, 40), terminal, next,
                new GuestServerDetailResponse.WindowsInstall(IMAGE, DISPLAY, "SPV-14174000", "Windows Server 2025 10.0.26100", 47, problems, devices, null, null, null, null, java.util.List.of(), java.util.List.of(), java.util.List.of(), failedInfs));
    }

    @Test
    @DisplayName("HF23 — 실패한 INF 가 있으면 펼친 목록(건수 · 폴더 · 경로 · 16진 종료 코드)과 안내 · 없으면 행 자체가 없다")
    void completedWithFailedInfs() throws Exception {
        UUID id = detailWith(completedCard(0, List.of(), true, null,
                List.of("7_intel-lan, PRO1000\\Winx64\\NDIS65\\v1q65x64.inf, 종료 코드 0xE000024B")));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-failed-infs")))
                .andExpect(content().string(containsString("실패한 INF (1)")))
                .andExpect(content().string(containsString("v1q65x64.inf, 종료 코드 0xE000024B")))
                .andExpect(content().string(not(containsString("서명 검증 실패로 묻지 않고 거절된 것"))));   // S22-3 SD-373 기술 설명 제거

        UUID clean = detailWith(completedCard(0, List.of(), true, null));
        mvc.perform(get("/provisioning/server/{id}", clean))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("data-failed-infs"))));
    }

    @Test
    @DisplayName("완료 · 종단(E4-1-a-4) — 완료 시각 · ComputerName · 드라이버 47 · 문제 장치 0 · '문제 장치 없음' · 종단 안내 · 설치 중 문구 없음")
    void completedTerminal() throws Exception {
        UUID id = detailWith(completedCard(0, List.of(), true, null));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("완료 2026-09-03 13:21:40, 컴퓨터 이름 SPV-14174000, 설치된 드라이버 47, 문제 장치 0")))   // HF11-1 — 라벨 뜻 정의
                .andExpect(content().string(containsString("문제 장치 0개")))
                .andExpect(content().string(containsString("프로비저닝이 끝났고")))
                .andExpect(content().string(not(containsString("다음 부팅에서 설치를 시작할 수 있습니다"))))   // CP5 F-2 — 종단 뒤 시제
                .andExpect(content().string(not(containsString("설치 중"))))
                .andExpect(content().string(not(containsString("첫 로그온 스크립트가 완료를 보고합니다"))))
                .andExpect(content().string(not(containsString("문제 장치 목록 ("))));   // details 미렌더(템플릿 주석의 문구는 제외)
    }

    @Test
    @DisplayName("완료 · 다음 단계 — '다음 단계로 넘어갔습니다 — 테스트' · 문제 장치 목록(접힘) 2건 + 안내")
    void completedNextPhaseWithProblems() throws Exception {
        UUID id = detailWith(completedCard(2, List.of("Unknown device (ACPI\\INT34C6)", "PCI Simple Communications Controller"),
                false, ProvisioningPhase.TESTING));
        mvc.perform(get("/provisioning/server/{id}", id))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("다음 단계로 넘어갔습니다: 테스트")))
                .andExpect(content().string(containsString("문제 장치 목록 (2)")))
                .andExpect(content().string(containsString("Unknown device (ACPI\\INT34C6)")))
                .andExpect(content().string(containsString("페이로드를 다시 조립하면")))
                .andExpect(content().string(not(containsString("문제 장치 0개"))))
                .andExpect(content().string(not(containsString("프로비저닝이 종단됐고"))));
    }
}
