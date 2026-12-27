package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.dto.request.UpdateGuestServerRequest;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.RetryBlock;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.exception.ProvisioningRetryRejectedException;
import com.example.serverprovision.execution.exception.ProvisioningStartRejectedException;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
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
 * U1 CP4 — {@link GuestServerCommandService} 단위 테스트. 인라인 수정(4필드, blank→null), 회수(멱등),
 * 유니크 위임, 404 를 검증한다. E1-0a — 프로비저닝 개시(happy / 재개시 409 / 회수 409) 추가.
 */
@ExtendWith(MockitoExtension.class)
class GuestServerCommandServiceTest {

    @Mock com.example.serverprovision.execution.collection.service.BiosCollectionGuard biosCollectionGuard;   // 기본 mock 은 빈 값이라 BIOS 자료 수집의 잠금이 없다

    @Mock

    StartNetworkPolicy startNetworkPolicy;   // U7 — 기본 빈 목록(막지 않음)


    @Mock GuestServerRepository guestServerRepository;
    @Mock ProvisioningProgressRepository provisioningProgressRepository;
    @Mock com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder provisioningHistoryRecorder;   // ES-2 D-5 — 수동 전환 원장 표식
    @Mock RetryPolicy retryPolicy;   // E2-1-b CP5 F-1 — 재시도 차단 판정(원장 사실 포함)은 정책이 든다
    @Mock com.example.serverprovision.execution.engine.phase.PhaseCursorAdvancer phaseCursorAdvancer;   // R13 — 개시 시 소급 완주 판정
    @Mock ApplicationEventPublisher eventPublisher;   // S7 — 실시간 스트림 신호 발행 검증
    @Mock com.example.serverprovision.execution.engine.WorkerObservations workerObservations;   // E2-4 O-3 — 회수 직전 파괴
    @Mock com.example.serverprovision.execution.engine.firmware.BmcContactBoard bmcContactBoard;   // HF48-1 — 회수 때 접촉 기록을 지운다
    @Mock com.example.serverprovision.execution.engine.phase.PhaseExecutorRegistry phaseExecutorRegistry;   // E4-1-a-3 — 수동 실패 뒷정리 훅
    @Mock com.example.serverprovision.execution.engine.phase.PhaseHalter phaseHalter;   // 회수 · 수동 실패의 뒷정리(HF71)
    @InjectMocks GuestServerCommandService service;

    private GuestServer server(UUID id) {
        return GuestServer.builder().id(id).systemUUID(UUID.randomUUID()).build();
    }

    private ProvisioningProgress seedProgress() {
        return ProvisioningProgress.builder()
                .currentStep(ProvisioningPhaseStep.DIAGNOSTIC_BOOTING)   // ES-2 seed 계약
                .lastTransitionAt(LocalDateTime.now())
                .build();
    }

    @Test
    @DisplayName("update — 4필드 갱신 + 빈 입력은 null 정규화")
    void update_appliesAndNormalizes() {
        UUID id = UUID.randomUUID();
        GuestServer s = server(id);
        given(guestServerRepository.findById(id)).willReturn(Optional.of(s));

        service.update(id, new UpdateGuestServerRequest(" web-01 ", "RE2108", "  ", null));

        assertThat(s.getName()).isEqualTo("web-01");        // trim
        assertThat(s.getModelName()).isEqualTo("RE2108");
        assertThat(s.getSerialNumber()).isNull();           // blank → null
        assertThat(s.getMemo()).isNull();
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(id));   // S7 — 다른 탭 동기화 신호
    }

    @Test
    @DisplayName("update — 없는 id → GuestServerNotFoundException")
    void update_notFound() {
        UUID id = UUID.randomUUID();
        given(guestServerRepository.findById(id)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(id, new UpdateGuestServerRequest("x", null, null, null)))
                .isInstanceOf(GuestServerNotFoundException.class);
    }

    @Test
    @DisplayName("decommission — 회수 시각 기록, 게스트 토큰 없앰(HF57)")
    void decommission_recordsTime() {
        UUID id = UUID.randomUUID();
        GuestServer s = server(id);
        s.issueTokenIfAbsent();
        given(guestServerRepository.findById(id)).willReturn(Optional.of(s));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.empty());

        service.decommission(id);

        assertThat(s.getDecommissionedAt()).isNotNull();
        assertThat(s.getGuestToken()).isNull();   // HF57 — 회수하면 게스트 토큰을 곧바로 없앤다
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(id));
    }

    @Test
    @DisplayName("decommission — 회수 사유로 뒷정리를 맡기고(회수 시각과 같은 now) 운동 표시를 비운다. 나머지 진행 신호는 그대로")
    void decommission_notifiesHalted() {
        UUID id = UUID.randomUUID();
        GuestServer s = server(id);
        ProvisioningProgress progress = seedProgress();
        progress.start(LocalDateTime.now());
        given(guestServerRepository.findById(id)).willReturn(Optional.of(s));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        service.decommission(id);

        verify(phaseHalter).halt(s, progress,
                com.example.serverprovision.execution.engine.phase.PhaseHaltCause.DECOMMISSIONED, s.getDecommissionedAt());
        assertThat(progress.isFailed()).isFalse();
        // HF71 — 운동 표시만 비운다. 어디까지 갔는지는 기록으로 남는다.
        assertThat(progress.getMotion()).isNull();
        assertThat(progress.getCurrentStep()).isNotNull();
        assertThat(progress.isStarted()).isTrue();
    }

    @Test
    @DisplayName("decommission — 펌웨어를 굽는 중이면 DisruptiveActionRejectedException(409, R13 후속)")
    void decommission_duringFlash_rejected() {
        UUID id = UUID.randomUUID();
        GuestServer s = server(id);
        ProvisioningProgress flashing = seedProgress();
        flashing.start(LocalDateTime.now());
        flashing.advanceToEntry(ProvisioningPhaseStep.BIOS_UPDATING, LocalDateTime.now());
        flashing.positionAt(ProvisioningPhaseStep.BIOS_UPDATING, LocalDateTime.now());
        given(guestServerRepository.findById(id)).willReturn(Optional.of(s));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(flashing));

        assertThatThrownBy(() -> service.decommission(id))
                .isInstanceOf(com.example.serverprovision.execution.exception.DisruptiveActionRejectedException.class);
        assertThat(s.getDecommissionedAt()).isNull();
    }

    @Test
    @DisplayName("decommission — 이미 회수된 서버는 최초 시각 보존(멱등)")
    void decommission_idempotent() {
        UUID id = UUID.randomUUID();
        LocalDateTime first = LocalDateTime.now().minusDays(1);
        GuestServer s = GuestServer.builder().id(id).systemUUID(UUID.randomUUID()).decommissionedAt(first).build();
        given(guestServerRepository.findById(id)).willReturn(Optional.of(s));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.empty());

        service.decommission(id);

        assertThat(s.getDecommissionedAt()).isEqualTo(first);
    }

    @Test
    @DisplayName("isNameTakenByOther / isSerialTakenByOther — repo 위임")
    void uniquenessQueries_delegate() {
        UUID id = UUID.randomUUID();
        given(guestServerRepository.existsByNameAndIdNot("dup", id)).willReturn(true);
        given(guestServerRepository.existsBySerialNumberAndIdNot("S1", id)).willReturn(false);

        assertThat(service.isNameTakenByOther(id, "dup")).isTrue();
        assertThat(service.isSerialTakenByOther(id, "S1")).isFalse();
    }

    // ==== 프로비저닝 개시 (E1-0a, DEC-26) ======================================

    @Test
    @DisplayName("startProvisioning — startedAt 기록 (개시 SSOT 가드 통과)")
    void start_records() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = seedProgress();
        given(guestServerRepository.findById(id)).willReturn(Optional.of(server(id)));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        service.startProvisioning(id);

        assertThat(progress.isStarted()).isTrue();
        // 수집 완주 표식(INFORMATION_PERSISTING)이 아니면 소급 완주 판정은 없다(R13)
        verify(phaseCursorAdvancer, never()).advanceOrComplete(any(), any(), any());
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(id));
    }

    @Test
    @DisplayName("startProvisioning(U7) — 허용 대역 밖이면 409 예외(사유 문구) · 개시 안 됨")
    void start_outsideAllowedRange_rejected() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = seedProgress();
        given(guestServerRepository.findById(id)).willReturn(Optional.of(server(id)));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));
        given(startNetworkPolicy.blocksOf(id)).willReturn(java.util.List.of(
                new com.example.serverprovision.execution.vo.StartNetworkBlock(
                        com.example.serverprovision.execution.enums.StartNetworkBlockKind.BMC_UNKNOWN, null, null)));

        assertThatThrownBy(() -> service.startProvisioning(id))
                .isInstanceOf(ProvisioningStartRejectedException.class)
                .hasMessage("BMC 주소를 아직 알 수 없습니다. 하드웨어 수집이 끝나 BMC 주소가 보고된 뒤 개시할 수 있습니다.");
        assertThat(progress.isStarted()).isFalse();
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    @DisplayName("startProvisioning(R13) — 수집 완주 대기(커서 INFORMATION_PERSISTING)면 유보된 완주 판정을 소급 집행")
    void start_afterCollectionDone_advancesRetroactively() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .currentStep(ProvisioningPhaseStep.INFORMATION_PERSISTING)   // 미개시 수집 완주 유보 상태
                .lastTransitionAt(LocalDateTime.now())
                .build();
        given(guestServerRepository.findById(id)).willReturn(Optional.of(server(id)));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        service.startProvisioning(id);

        assertThat(progress.isStarted()).isTrue();
        verify(phaseCursorAdvancer).advanceOrComplete(eq(progress), eq(id), any());
    }

    @Test
    @DisplayName("startProvisioning(R13) — 실패 상태(미개시 진단 실패) → ProvisioningStartRejectedException(재시도 안내)")
    void start_failed_rejected() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = seedProgress();
        progress.markFailed(LocalDateTime.now());   // 미개시 진단 창의 게스트 FAILED 보고 재현
        given(guestServerRepository.findById(id)).willReturn(Optional.of(server(id)));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        assertThatThrownBy(() -> service.startProvisioning(id))
                .isInstanceOf(ProvisioningStartRejectedException.class)
                .hasMessageContaining("재시도");
        verify(phaseCursorAdvancer, never()).advanceOrComplete(any(), any(), any());
    }

    @Test
    @DisplayName("startProvisioning — 이미 개시된 서버 → ProvisioningStartRejectedException(409 안전망)")
    void start_alreadyStarted_rejected() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = seedProgress();
        progress.start(LocalDateTime.now());
        given(guestServerRepository.findById(id)).willReturn(Optional.of(server(id)));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        assertThatThrownBy(() -> service.startProvisioning(id))
                .isInstanceOf(ProvisioningStartRejectedException.class)
                .hasMessageContaining("이미 개시");
        verify(eventPublisher, never()).publishEvent(any());   // 거절 = 신호 없음
    }

    @Test
    @DisplayName("startProvisioning — 회수된 서버 → ProvisioningStartRejectedException(409 안전망)")
    void start_decommissioned_rejected() {
        UUID id = UUID.randomUUID();
        GuestServer decommissioned = GuestServer.builder()
                .id(id).systemUUID(UUID.randomUUID()).decommissionedAt(LocalDateTime.now()).build();
        given(guestServerRepository.findById(id)).willReturn(Optional.of(decommissioned));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(seedProgress()));

        assertThatThrownBy(() -> service.startProvisioning(id))
                .isInstanceOf(ProvisioningStartRejectedException.class)
                .hasMessageContaining("회수");
    }

    @Test
    @DisplayName("startProvisioning — 없는 id → GuestServerNotFoundException")
    void start_notFound() {
        UUID id = UUID.randomUUID();
        given(guestServerRepository.findById(id)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.startProvisioning(id))
                .isInstanceOf(GuestServerNotFoundException.class);
    }

    // ==== 수동 실패 전환 · 재시도 (E1-2, DEC-4) + S7 발행 검증 ==================

    @Test
    @DisplayName("markFailedManually — 실패 신호 + 운영자 표식 원장 instant 행(ES-2 D-5) + 변화 신호 발행")
    void markFailedManually_records_andPublishes() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .guestServer(server(id))
                .currentStep(ProvisioningPhaseStep.INFORMATION_COLLECTING).lastTransitionAt(LocalDateTime.now())
                .startedAt(LocalDateTime.now())
                .build();
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        service.markFailedManually(id);

        assertThat(progress.isFailed()).isTrue();
        assertThat(progress.getCurrentStep()).isEqualTo(ProvisioningPhaseStep.INFORMATION_COLLECTING);   // 커서 유지
        // 수동 전환 표식 = 원장 instant 행(커서 step · FAILED · origin=operator) — 옛 null 컬럼 표식 대체
        verify(provisioningHistoryRecorder).recordInstant(
                any(), org.mockito.ArgumentMatchers.eq(ProvisioningPhaseStep.INFORMATION_COLLECTING),
                org.mockito.ArgumentMatchers.eq(com.example.serverprovision.execution.enums.ProvisioningStatus.FAILED),
                org.mockito.ArgumentMatchers.eq(
                        com.example.serverprovision.execution.entity.ProvisioningHistory.OPERATOR_ORIGIN_META),
                any());
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(id));
    }

    @Test
    @DisplayName("retry — 실패 신호 해제(커서 유지) + 변화 신호 발행")
    void retry_clearsFailed_andPublishes() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .guestServer(server(id))
                .currentStep(ProvisioningPhaseStep.INFORMATION_COLLECTING).lastTransitionAt(LocalDateTime.now())
                .startedAt(LocalDateTime.now())
                .failedAt(LocalDateTime.now())
                .build();
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        service.retry(id);

        assertThat(progress.isFailed()).isFalse();
        assertThat(progress.currentPhase()).isEqualTo(ProvisioningPhase.DIAGNOSE_LINUX);   // 커서 유지
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(id));
    }

    @Test
    @DisplayName("retry — phase 실행기가 정한 진입 step 으로 되감는다(HF15-2 · RAID 는 인벤토리 수집부터)")
    void retry_rewindsToExecutorEntryStep() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .guestServer(server(id))
                .currentStep(ProvisioningPhaseStep.RAID_APPLYING).lastTransitionAt(LocalDateTime.now())
                .startedAt(LocalDateTime.now())
                .failedAt(LocalDateTime.now())
                .build();
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));
        var raidExecutor = org.mockito.Mockito.mock(
                com.example.serverprovision.execution.engine.phase.ProvisioningPhaseExecutor.class);
        given(raidExecutor.retryEntryStep(progress)).willReturn(ProvisioningPhaseStep.RAID_INVENTORY_COLLECTING);
        given(phaseExecutorRegistry.find(ProvisioningPhase.RAID_CONFIGURATION)).willReturn(Optional.of(raidExecutor));

        service.retry(id);

        assertThat(progress.isFailed()).isFalse();
        assertThat(progress.getCurrentStep()).isEqualTo(ProvisioningPhaseStep.RAID_INVENTORY_COLLECTING);
        // HF48-3: 실패가 걷힌 뒤 그 단계의 실행기에 알린다. 재시도한 사실을 원장에 남길 단계가 적는다.
        verify(raidExecutor).onRetried(org.mockito.ArgumentMatchers.eq(progress.getGuestServer()),
                org.mockito.ArgumentMatchers.eq(progress), org.mockito.ArgumentMatchers.any());
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(id));
    }

    @Test
    @DisplayName("retry — 펌웨어 flash 실패는 차단(409) + 신호 없음")
    void retry_firmwareBlocked_rejectedWithoutSignal() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .guestServer(server(id))
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(LocalDateTime.now())
                .startedAt(LocalDateTime.now())
                .failedAt(LocalDateTime.now())
                .build();
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));
        given(retryPolicy.blockOf(progress)).willReturn(Optional.of(RetryBlock.FIRMWARE_FLASH));   // 굽다가 난 실패 — 정책이 차단으로 판정

        assertThatThrownBy(() -> service.retry(id))
                .isInstanceOf(ProvisioningRetryRejectedException.class);
        verify(eventPublisher, never()).publishEvent(any());
    }

    // ==== U6 — 회수 서버 영구 삭제(purge) =====================================

    private GuestServer decommissioned(UUID id, UUID systemUUID) {
        GuestServer g = GuestServer.builder().id(id).systemUUID(systemUUID).build();
        g.decommission(LocalDateTime.now());
        return g;
    }

    @Test
    @DisplayName("purge — 회수 + suffix 일치(대소문자 관대)면 삭제하고 변경 신호를 발행한다")
    void purge_decommissionedAndMatched_deletes() {
        UUID id = UUID.randomUUID();
        UUID systemUUID = UUID.fromString("4c4c4544-0037-5a10-8054-b7c04f464331");
        GuestServer g = decommissioned(id, systemUUID);
        given(guestServerRepository.findById(id)).willReturn(Optional.of(g));

        service.purge(id, " B7C04F464331 ");   // 대문자 + 여백 — 관대 대조

        verify(guestServerRepository).delete(g);
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(id));
    }

    @Test
    @DisplayName("purge — 회수되지 않은 서버는 409 (UI 가 섹션을 안 내므로 direct POST 안전망)")
    void purge_notDecommissioned_conflict() {
        UUID id = UUID.randomUUID();
        given(guestServerRepository.findById(id)).willReturn(Optional.of(server(id)));

        assertThatThrownBy(() -> service.purge(id, "whatever"))
                .isInstanceOf(com.example.serverprovision.execution.exception.GuestServerNotDecommissionedException.class);
        verify(guestServerRepository, never()).delete(any(GuestServer.class));
    }

    @Test
    @DisplayName("purge — suffix 불일치는 400 (TypedNameMismatchException 재사용 — 확인 입력 계약)")
    void purge_suffixMismatch_badRequest() {
        UUID id = UUID.randomUUID();
        UUID systemUUID = UUID.fromString("4c4c4544-0037-5a10-8054-b7c04f464331");
        given(guestServerRepository.findById(id)).willReturn(Optional.of(decommissioned(id, systemUUID)));

        assertThatThrownBy(() -> service.purge(id, "wrong-suffix"))
                .isInstanceOf(com.example.serverprovision.global.exception.TypedNameMismatchException.class);
        verify(guestServerRepository, never()).delete(any(GuestServer.class));
    }

    @Test
    @DisplayName("purge — 없는 서버는 404")
    void purge_missing_notFound() {
        UUID id = UUID.randomUUID();
        given(guestServerRepository.findById(id)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.purge(id, "x"))
                .isInstanceOf(GuestServerNotFoundException.class);
    }

    @Test
    @DisplayName("도메인 SSOT — purgeBlockReason(비회수만 사유) · systemUUIDSuffix(마지막 '-' 다음 값)")
    void purgeDomainMethods() {
        UUID systemUUID = UUID.fromString("4c4c4544-0037-5a10-8054-b7c04f464331");
        GuestServer active = GuestServer.builder().id(UUID.randomUUID()).systemUUID(systemUUID).build();

        assertThat(active.purgeBlockReason()).isNotNull();
        assertThat(active.systemUUIDSuffix()).isEqualTo("b7c04f464331");

        active.decommission(LocalDateTime.now());
        assertThat(active.purgeBlockReason()).isNull();
    }

    @Test
    @DisplayName("도메인 SSOT — powerControlBlockReason: 회수 > 굽는 중 > 가능(null)")
    void powerControlBlockReason() {
        GuestServer g = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        ProvisioningProgress quiet = org.mockito.Mockito.mock(ProvisioningProgress.class);
        ProvisioningProgress flashing = org.mockito.Mockito.mock(ProvisioningProgress.class);
        given(flashing.powerControlBlockReason()).willReturn(ProvisioningProgress.FLASHING_BLOCK_REASON);

        assertThat(g.powerControlBlockReason(quiet)).isNull();
        assertThat(g.powerControlBlockReason(null)).isNull();
        assertThat(g.powerControlBlockReason(flashing)).contains("굽는 중");
        g.decommission(LocalDateTime.now());
        assertThat(g.powerControlBlockReason(flashing)).contains("회수된 서버");   // 회수가 우선
    }

    @Test
    @DisplayName("markFailedManually — 커서 phase 의 실행기에 운영자 실패 사유로 뒷정리를 맡긴다(E4-1-a-3 CP5 F-1)")
    void markFailedManually_callsPhaseHook() {
        UUID id = UUID.randomUUID();
        GuestServer server = GuestServer.builder().id(id).systemUUID(UUID.randomUUID()).build();
        ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(com.example.serverprovision.execution.enums.ProvisioningPhaseStep.OS_INSTALLING)
                .lastTransitionAt(LocalDateTime.now()).build();
        progress.start(LocalDateTime.now());
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(GuestServerCommandService.class);
        var lines = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        lines.start();
        logger.addAppender(lines);
        try {
            service.markFailedManually(id);
        } finally {
            logger.detachAppender(lines);
        }

        assertThat(progress.isFailed()).isTrue();
        assertThat(lines.list).extracting(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .containsExactly("[provisioning] " + id + " — 운영자 수동 실패 전환 : step=OS_INSTALLING");
        verify(phaseHalter).halt(server, progress,
                com.example.serverprovision.execution.engine.phase.PhaseHaltCause.OPERATOR_FAILED, progress.getFailedAt());
    }
    @Test
    @DisplayName("decommission: BIOS 자료 수집이 진행 중이면 그 사유로 409 다. 회수 시각을 적지 않는다")
    void decommission_duringBiosCollection_rejected() {
        UUID id = UUID.randomUUID();
        GuestServer s = server(id);
        given(guestServerRepository.findById(id)).willReturn(Optional.of(s));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.empty());
        given(biosCollectionGuard.powerAndRecallBlockReason(id))
                .willReturn(Optional.of("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));

        assertThatThrownBy(() -> service.decommission(id))
                .isInstanceOf(com.example.serverprovision.execution.exception.DisruptiveActionRejectedException.class)
                .hasMessageContaining("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
        assertThat(s.getDecommissionedAt()).isNull();
    }

    // ==== HF48-1 — 착수 전 대기에서 그만두기 ====================================

    private ProvisioningProgress beforeFlashStart(UUID id) {
        ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID())
                .guestServer(server(id))
                .currentStep(ProvisioningPhaseStep.DIAGNOSTIC_BOOTING).lastTransitionAt(LocalDateTime.now())
                .build();
        progress.start(LocalDateTime.now());
        progress.advanceToEntry(ProvisioningPhaseStep.BIOS_UPDATING, LocalDateTime.now());
        return progress;
    }

    @Test
    @DisplayName("HF48-1 markFailedManually — 펌웨어 업데이트 단계의 착수 전(BMC 첫 접촉 대기)에는 그만둘 수 있다")
    void markFailedManually_beforeFlashStart_isAllowed() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = beforeFlashStart(id);
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        service.markFailedManually(id);

        assertThat(progress.isFailed()).isTrue();
        verify(provisioningHistoryRecorder).recordInstant(
                any(), org.mockito.ArgumentMatchers.eq(ProvisioningPhaseStep.BIOS_UPDATING),
                org.mockito.ArgumentMatchers.eq(com.example.serverprovision.execution.enums.ProvisioningStatus.FAILED),
                org.mockito.ArgumentMatchers.eq(
                        com.example.serverprovision.execution.entity.ProvisioningHistory.OPERATOR_ORIGIN_META),
                any());
    }

    @Test
    @DisplayName("HF48-1 markFailedManually — 굽기 명령을 보낸 뒤에는 굽는 중이라는 사유로 거절한다(409)")
    void markFailedManually_afterFlashStart_rejectedAsDisruptive() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = beforeFlashStart(id);
        progress.positionAt(ProvisioningPhaseStep.BIOS_UPDATING, LocalDateTime.now());
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        assertThatThrownBy(() -> service.markFailedManually(id))
                .isInstanceOf(com.example.serverprovision.execution.exception.DisruptiveActionRejectedException.class)
                .hasMessageContaining("펌웨어를 굽는 중");
        assertThat(progress.isFailed()).isFalse();
    }

    @Test
    @DisplayName("HF48-1 decommission — 착수 전 대기에서는 회수되고, 워커와 겹치지 않게 진행 기록의 버전을 올리며 접촉 기록을 지운다")
    void decommission_beforeFlashStart_locksProgressAndClearsContact() {
        UUID id = UUID.randomUUID();
        GuestServer s = server(id);
        ProvisioningProgress progress = beforeFlashStart(id);
        given(guestServerRepository.findById(id)).willReturn(Optional.of(s));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        service.decommission(id);

        assertThat(s.getDecommissionedAt()).isNotNull();
        verify(provisioningProgressRepository).forceVersionIncrement(progress);
        verify(bmcContactBoard).clear(id);
    }

    @Test
    @DisplayName("HF48-1 decommission — 펌웨어 업데이트 단계가 아니면 진행 기록의 버전을 올리지 않는다")
    void decommission_outsideFirmwarePhase_doesNotLock() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = seedProgress();
        progress.start(LocalDateTime.now());
        given(guestServerRepository.findById(id)).willReturn(Optional.of(server(id)));
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        service.decommission(id);

        verify(provisioningProgressRepository, org.mockito.Mockito.never()).forceVersionIncrement(any());
    }

    @Test
    @DisplayName("HF48-1 powerControlBlockReason — 착수 전에는 굽는 중이 아니라 준비하는 중이라는 사유로 막는다")
    void powerControlBlockReason_beforeFlashStart() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress beforeStart = beforeFlashStart(id);

        assertThat(server(id).powerControlBlockReason(beforeStart))
                .isEqualTo("펌웨어 업데이트를 준비하는 중에는 사용할 수 없습니다.");

        beforeStart.positionAt(ProvisioningPhaseStep.BIOS_UPDATING, LocalDateTime.now());
        assertThat(server(id).powerControlBlockReason(beforeStart)).isEqualTo("펌웨어를 굽는 중에는 사용할 수 없습니다.");
    }

    @Test
    @DisplayName("HF48-1 retryBeforePowerOn — 펌웨어 업데이트 단계의 실패면 재시도하지 않고 거절한다. 실패는 그대로 남는다")
    void retryBeforePowerOn_firmwareFailure_rejectedWithoutRetry() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .guestServer(server(id))
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(LocalDateTime.now())
                .startedAt(LocalDateTime.now())
                .failedAt(LocalDateTime.now())
                .build();
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        assertThatThrownBy(() -> service.retryBeforePowerOn(id))
                .isInstanceOf(com.example.serverprovision.execution.exception.DisruptiveActionRejectedException.class)
                .hasMessageContaining("재시도한 뒤 전원을 직접 켤 수 없습니다");

        assertThat(progress.isFailed()).isTrue();
        verify(eventPublisher, org.mockito.Mockito.never()).publishEvent(any());
    }

    @Test
    @DisplayName("HF48-1 retryBeforePowerOn — 다른 단계의 실패는 종전대로 재시도한다")
    void retryBeforePowerOn_otherPhase_retries() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .guestServer(server(id))
                .currentStep(ProvisioningPhaseStep.INFORMATION_COLLECTING).lastTransitionAt(LocalDateTime.now())
                .startedAt(LocalDateTime.now())
                .failedAt(LocalDateTime.now())
                .build();
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));

        service.retryBeforePowerOn(id);

        assertThat(progress.isFailed()).isFalse();
        verify(eventPublisher).publishEvent(new GuestServerChangedEvent(id));
    }


    @Test
    @DisplayName("HF48-3 retry: 펌웨어 업데이트 단계의 실패를 재시도하면 그 단계의 실행기가 재시도 줄을 커서 자리에 남긴다")
    void retry_firmwarePhaseWritesTheRetryRow() {
        UUID id = UUID.randomUUID();
        ProvisioningProgress progress = ProvisioningProgress.builder()
                .guestServer(server(id))
                .currentStep(ProvisioningPhaseStep.BMC_UPDATING).lastTransitionAt(LocalDateTime.now())
                .startedAt(LocalDateTime.now())
                .failedAt(LocalDateTime.now())
                .build();
        given(guestServerRepository.existsById(id)).willReturn(true);
        given(provisioningProgressRepository.findByGuestServer_Id(id)).willReturn(Optional.of(progress));
        var firmwareExecutor = new com.example.serverprovision.execution.engine.firmware.FirmwareUpdatingExecutor(
                org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.firmware.FirmwareResolutionProvider.class),
                new com.example.serverprovision.execution.engine.firmware.FlashLedger(provisioningHistoryRecorder));
        given(phaseExecutorRegistry.find(ProvisioningPhase.FIRMWARE_UPDATING)).willReturn(Optional.of(firmwareExecutor));

        service.retry(id);

        org.mockito.ArgumentCaptor<String> meta = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<LocalDateTime> at = org.mockito.ArgumentCaptor.forClass(LocalDateTime.class);
        verify(provisioningHistoryRecorder).recordInstant(org.mockito.ArgumentMatchers.eq(progress.getGuestServer()),
                org.mockito.ArgumentMatchers.eq(ProvisioningPhaseStep.BMC_UPDATING),
                org.mockito.ArgumentMatchers.eq(com.example.serverprovision.execution.enums.ProvisioningStatus.SUCCEEDED),
                meta.capture(), at.capture());
        assertThat(meta.getValue()).contains("\"origin\":\"retry\"").contains("운영자가 재시도했습니다.");
        assertThat(at.getValue()).isEqualTo(progress.getLastTransitionAt());   // 재시도 시각 = 실패가 걷힌 전이 시각
        assertThat(progress.isFailed()).isFalse();
    }
}
