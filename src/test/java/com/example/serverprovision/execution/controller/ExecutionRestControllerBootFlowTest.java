package com.example.serverprovision.execution.controller;

import com.example.serverprovision.execution.dto.BootIPXEInfoRequest;
import com.example.serverprovision.execution.service.GuestRegistration;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.execution.exception.BoardModelInTrashException;
import com.example.serverprovision.execution.exception.BoardAutoRegisterRaceException;
import com.example.serverprovision.execution.engine.boot.BootScriptDispatcher;
import com.example.serverprovision.execution.engine.boot.BootService;
import com.example.serverprovision.execution.engine.phase.PhaseExecutorRegistry;
import com.example.serverprovision.execution.engine.phase.ProvisioningPhaseExecutor;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.GuestServerRegistrationService;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E1-0b CP4 — {@code /boot} text/plain dispatch 통합. 판정(BootScriptDispatcher · registry)은
 * 실빈으로 배선해 매트릭스 행별 <b>스크립트 바디 문자열</b>까지 검증한다(T0 규약).
 * 예외 → 200 재시도 스크립트 변환(컨트롤러 내장 경계)도 실경로다.
 */
@WebMvcTest(controllers = ExecutionRestController.class)
@Import({ BootService.class, BootScriptDispatcher.class, PhaseExecutorRegistry.class,
        com.example.serverprovision.execution.engine.boot.PhaseEntryGate.class, com.example.serverprovision.execution.engine.phase.PhaseHalter.class,
        com.example.serverprovision.execution.engine.phase.HoldTtlPolicy.class,
        ExecutionRestControllerBootFlowTest.FakeDiagnoseExecutor.class,
        com.example.serverprovision.execution.config.PxeBootProperties.class, com.example.serverprovision.execution.engine.boot.PxeBootUrls.class })   // S19-2 — base-url 없음 = 상대 재진입
class ExecutionRestControllerBootFlowTest {

    /** dispatch 7행(실행기 위임) 검증용 가짜 실행기 — DIAGNOSE_LINUX 만 등록(다른 phase 는 HOLD 유지). */
    @TestConfiguration
    static class FakeDiagnoseExecutor {
        @Bean
        ProvisioningPhaseExecutor fakeDiagnose() {
            return new ProvisioningPhaseExecutor() {
                @Override public ProvisioningPhase phase() { return ProvisioningPhase.DIAGNOSE_LINUX; }
                @Override public String bootScript(GuestServer s, ProvisioningProgress p, String q) {
                    return "#!ipxe\n# FAKE-DIAGNOSE-CHAINLOAD q=" + q + "\n";
                }
            };
        }
    }

    @Autowired MockMvc mvc;

    @MockitoBean GuestServerRegistrationService registrationService;
    // E2-1-b — 진입 게이트가 쓰는 협력자. 진단 흐름은 판정 대상이 아니라 기본 mock 으로 충분하다.
    @MockitoBean com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder provisioningHistoryRecorder;
    @MockitoBean ProvisioningProgressRepository progressRepository;
    @MockitoBean com.example.serverprovision.execution.repository.ProvisioningHistoryRepository historyRepository;   // HF71 — 멈춤의 뒷정리
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static final LocalDateTime T = LocalDateTime.of(2026, 7, 18, 12, 0);

    private GuestServer server(LocalDateTime decommissionedAt) {
        return GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID())
                .decommissionedAt(decommissionedAt).build();
    }

    private ProvisioningProgress.ProvisioningProgressBuilder progress() {
        return ProvisioningProgress.builder()
                .currentStep(ProvisioningPhaseStep.DIAGNOSTIC_BOOTING).lastTransitionAt(T);   // ES-2 seed 계약
    }

    /** 등록 결과·progress 를 고정하고 /boot 를 호출한다. */
    private ResultActions boot(GuestServer s, ProvisioningProgress p) throws Exception {
        given(registrationService.initialRegistry(any(BootIPXEInfoRequest.class))).willReturn(GuestRegistration.of(s));
        given(progressRepository.findByGuestServer_Id(s.getId())).willReturn(Optional.of(p));
        return mvc.perform(get("/api/pxe/v1/boot")
                .queryParam("macAddress", "aa:bb:cc:dd:ee:ff").queryParam("ipAddress", "10.20.3.11")
                .queryParam("systemUUID", "11111111-1111-1111-1111-111111111111")
                .queryParam("vendor", "Giga Computing").queryParam("boardModel", "MS03-CE0"));
    }

    // ==== dispatch 매트릭스 — 행별 스크립트 바디 ==============================

    @Test
    @DisplayName("2행 — 회수된 서버: 대기 + 회수 안내")
    void row2_decommissioned() throws Exception {
        boot(server(T), progress().build())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/plain"))
                .andExpect(content().string(containsString("#!ipxe")))
                .andExpect(content().string(containsString("decommissioned server")))
                .andExpect(content().string(containsString("chain /api/pxe/v1/boot?")))
                .andExpect(content().string(containsString("systemUUID=11111111")));
    }

    @Test
    @DisplayName("3행 — 실패 상태: 실패 지점 안내 + 운영자 대기")
    void row3_failed() throws Exception {
        // ES-2 D-5 — 실패 지점 = 커서(failed_step_code 소멸).
        boot(server(null), progress().startedAt(T).failedAt(T)
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).build())
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("FAILED at BIOS_UPDATING")));
    }

    @Test
    @DisplayName("4행 이분(E1-2) — 완주 + OS 설치 전 → 입고 검수 대기 / OS 설치 후 → exit")
    void row4_completed() throws Exception {
        // 진단만 완주(커서 < OS_INSTALLING) = 입고 검수 대기 — OS 없는 베어메탈에 exit 는 부팅 실패 루프
        boot(server(null), progress().startedAt(T)
                .currentStep(ProvisioningPhaseStep.INFORMATION_PERSISTING).completedAt(T).build())
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("awaiting assignment")))
                .andExpect(content().string(not(containsString("exit"))));
        // OS 설치 이후 커서 = 기존 exit 폴스루 유지
        boot(server(null), progress().startedAt(T)
                .currentStep(ProvisioningPhaseStep.OS_SETTING).completedAt(T).build())
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("exit")))
                .andExpect(content().string(not(containsString("chain"))));
    }

    @Test
    @DisplayName("R13 — 미개시 + 진단 커서: 개시 게이트 없이 진단 실행기로 위임(자동 진행)")
    void row5_notStarted_autoProceedsToDiagnostic() throws Exception {
        boot(server(null), progress().build())
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("waiting for provisioning start"))))
                .andExpect(content().string(containsString("FAKE-DIAGNOSE-CHAINLOAD")));
    }

    @Test
    @DisplayName("6행 — 실행기 미등록 phase: HOLD 명시 대기 (silent 통과 금지)")
    void row6_hold() throws Exception {
        boot(server(null), progress().startedAt(T)
                .currentStep(ProvisioningPhaseStep.OS_INSTALLING).build())
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("OS_INSTALLING not implemented yet (HOLD)")));
    }

    @Test
    @DisplayName("7행 — 실행기 등록 phase: 실행기 bootScript 위임 (쿼리 관통)")
    void row7_executorDelegation() throws Exception {
        boot(server(null), progress().startedAt(T).build())   // seed 커서가 이미 진단 phase
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("FAKE-DIAGNOSE-CHAINLOAD")))
                .andExpect(content().string(containsString("systemUUID=11111111")));
    }

    @Test
    @DisplayName("S23-2-4 — 이번 부팅에서 보드를 자동 등록하면 응답 스크립트 첫 줄 뒤에 안내 echo 가 붙는다")
    void autoRegisteredBoard_noticeEcho() throws Exception {
        GuestServer s = server(null);
        BoardModel auto = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS99-XX0").build();
        given(registrationService.initialRegistry(any(BootIPXEInfoRequest.class))).willReturn(new GuestRegistration(s, auto));
        given(progressRepository.findByGuestServer_Id(s.getId())).willReturn(Optional.of(progress().startedAt(T).build()));

        mvc.perform(get("/api/pxe/v1/boot").queryParam("systemUUID", "11111111-1111-1111-1111-111111111111")
                        .queryParam("macAddress", "aa:bb:cc:dd:ee:ff").queryParam("ipAddress", "10.20.3.11")
                        .queryParam("vendor", "Giga Computing").queryParam("boardModel", "MS99-XX0-000"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.startsWith(
                        "#!ipxe\necho [provision] new board model MS99-XX0 registered as unverified.")))
                .andExpect(content().string(containsString("FAKE-DIAGNOSE-CHAINLOAD")));
    }

    // ==== 예외 → 200 재시도 스크립트 (PXE 채널 경계) ==========================

    @Test
    @DisplayName("예외 변환 — 미등록 보드(404 계열) → 200 + 재시도 스크립트 (JSON 미노출)")
    void error_unknownBoard_becomesRetryScript() throws Exception {
        willThrow(new BoardModelNotFoundException(Vendor.GIGABYTE, "NOPE"))
                .given(registrationService).initialRegistry(any());

        mvc.perform(get("/api/pxe/v1/boot").queryParam("systemUUID", "11111111-1111-1111-1111-111111111111")
                        .queryParam("macAddress", "aa:bb:cc:dd:ee:ff").queryParam("ipAddress", "10.20.3.11")
                        .queryParam("vendor", "Giga Computing").queryParam("boardModel", "NOPE"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/plain"))
                .andExpect(content().string(containsString("server error. retrying")))
                // JSON 미노출 — 중괄호 자체가 아니라 JSON 본문의 시작(`{"`)을 본다: iPXE 변수 `${ip}` 도 중괄호를 쓴다(HF10)
                .andExpect(content().string(not(containsString("{\""))));
    }

    @Test
    @DisplayName("E4-1-b-7 CP5 O-5 — 형식이 틀린 MAC · IP 는 등록 전에 요청 검증에서 막는다(200 + 재시도 스크립트, 등록 미호출)")
    void malformedMacOrIp_rejectedBeforeRegistry() throws Exception {
        mvc.perform(get("/api/pxe/v1/boot").queryParam("systemUUID", "11111111-1111-1111-1111-111111111111")
                        .queryParam("macAddress", "00:1f:c6:00::").queryParam("ipAddress", "10.20.3.11")
                        .queryParam("vendor", "Giga Computing").queryParam("boardModel", "MS03-CE0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("server error. retrying")));
        mvc.perform(get("/api/pxe/v1/boot").queryParam("systemUUID", "11111111-1111-1111-1111-111111111111")
                        .queryParam("macAddress", "aa:bb:cc:dd:ee:ff").queryParam("ipAddress", "10.20.3.999")
                        .queryParam("vendor", "Giga Computing").queryParam("boardModel", "MS03-CE0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("server error. retrying")));
        org.mockito.Mockito.verify(registrationService, org.mockito.Mockito.never()).initialRegistry(any());
    }

    @Test
    @DisplayName("S23-2-4 — 휴지통에 같은 이름의 보드(404 계열) → 200 + 복구 안내가 담긴 재시도 스크립트")
    void error_boardInTrash_retryScriptWithNotice() throws Exception {
        willThrow(new BoardModelInTrashException(Vendor.GIGABYTE, "MS99-XX0"))
                .given(registrationService).initialRegistry(any());

        mvc.perform(get("/api/pxe/v1/boot").queryParam("systemUUID", "11111111-1111-1111-1111-111111111111")
                        .queryParam("vendor", "Giga Computing").queryParam("boardModel", "MS99-XX0-000"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("echo [provision] board model MS99-XX0 is in trash. restore it on the console. retrying...")))
                .andExpect(content().string(containsString("chain /api/pxe/v1/boot?")))
                .andExpect(content().string(not(containsString("server error"))));
    }

    @Test
    @DisplayName("S23-2-4 — 같은 새 모델 동시 등록(409) → 200 + 다른 서버가 먼저 등록했다는 재시도 스크립트")
    void error_autoRegisterRace_retryScriptWithNotice() throws Exception {
        willThrow(new BoardAutoRegisterRaceException(Vendor.GIGABYTE, "MS99-XX0"))
                .given(registrationService).initialRegistry(any());

        mvc.perform(get("/api/pxe/v1/boot").queryParam("systemUUID", "11111111-1111-1111-1111-111111111111")
                        .queryParam("vendor", "Giga Computing").queryParam("boardModel", "MS99-XX0-000"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("echo [provision] board model MS99-XX0 was just registered by another server. retrying...")))
                .andExpect(content().string(not(containsString("server error"))));
    }

    @Test
    @DisplayName("예외 변환 — 형식 오류(IllegalArgument) → 200 + 재시도 스크립트")
    void error_malformed_becomesRetryScript() throws Exception {
        willThrow(new IllegalArgumentException("systemUUID 형식 오류"))
                .given(registrationService).initialRegistry(any());

        mvc.perform(get("/api/pxe/v1/boot").queryParam("systemUUID", "bad"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("server error. retrying")));
    }

    @Test
    @DisplayName("HF64 장비 UUID 가 비었거나 형식이 틀리면 요청 검증(400 분류)에서 끝나 등록까지 가지 않는다. 응답은 그대로 200 + 재시도 스크립트")
    void error_missingOrMalformedUuid_rejectedAtValidation() throws Exception {
        mvc.perform(get("/api/pxe/v1/boot").queryParam("mac", "aa:bb:cc:dd:ee:ff"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("server error. retrying")));
        mvc.perform(get("/api/pxe/v1/boot").queryParam("systemUUID", "not-a-uuid"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("server error. retrying")));
        org.mockito.Mockito.verify(registrationService, org.mockito.Mockito.never()).initialRegistry(any());
    }

    @Test
    @DisplayName("예외 변환 — 낙관적 락 충돌 → 200 + 재시도 스크립트 (재부팅 폴링이 자연 재시도)")
    void error_optimisticLock_becomesRetryScript() throws Exception {
        willThrow(new OptimisticLockingFailureException("동시 갱신"))
                .given(registrationService).initialRegistry(any());

        mvc.perform(get("/api/pxe/v1/boot").queryParam("systemUUID", "11111111-1111-1111-1111-111111111111"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("server error. retrying")));
    }
}
