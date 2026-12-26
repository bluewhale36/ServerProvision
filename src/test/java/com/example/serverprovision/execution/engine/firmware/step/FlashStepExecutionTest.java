package com.example.serverprovision.execution.engine.firmware.step;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.BmcIdentityGuard;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.firmware.FlashRequestConfirmation;
import com.example.serverprovision.execution.engine.firmware.FlashStartRecordedEvent;
import com.example.serverprovision.execution.engine.firmware.FlashTaskLookup;
import com.example.serverprovision.execution.engine.firmware.FlashTaskState;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import com.example.serverprovision.execution.engine.phase.PhaseCursorAdvancer;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.service.BmcAddressRediscovery;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.execution.vo.MacAddressVO;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.global.redfish.RedfishResetType;
import com.example.serverprovision.global.redfish.RedfishTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.env.MockEnvironment;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * E2-2 — 각 행이 실제로 무엇을 하는가. 특히 <b>신원 확인이 통과하지 못하면 그 아래 호출을 한 줄도
 * 내지 않는다</b>는 것(D-11)과, 축이 <b>따로 성패한다</b>는 것(D-2)을 고정한다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FlashStepExecutionTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 8, 23, 12, 0);
    private static final String SERIAL = "QG260700082";

    @Mock ProvisioningHistoryRecorder recorder;
    @Mock FirmwareUpdateProvider provider;
    @Mock RedfishPowerService powerService;
    @Mock BmcAddressRediscovery rediscovery;
    @Mock FirmwareImageTokenRegistry tokenRegistry;
    @Mock PhaseCursorAdvancer cursorAdvancer;
    @Mock org.springframework.context.ApplicationEventPublisher events;
    @Mock com.example.serverprovision.execution.repository.ProvisioningProgressRepository progressRepository;
    @Mock com.example.serverprovision.execution.engine.firmware.InstalledFirmwareRecorder installedFirmware;

    private FlashLedger ledger;
    private FlashTimeoutPolicy timeoutPolicy;
    private final com.example.serverprovision.execution.engine.WorkerObservations observations = new com.example.serverprovision.execution.engine.WorkerObservations();
    private final com.example.serverprovision.execution.engine.firmware.FlashProgressBoard progressBoard = new com.example.serverprovision.execution.engine.firmware.FlashProgressBoard();
    private final com.example.serverprovision.execution.engine.firmware.BmcContactBoard contactBoard =
            new com.example.serverprovision.execution.engine.firmware.BmcContactBoard(new MockEnvironment());
    private BmcIdentityGuard guard;
    private FlashRequestConfirmation confirmation;
    /** 굽기 행이 연 시작 기록. 작업 경로는 요청이 받아들여진 뒤에 다른 자리에서 적힌다. */
    private ProvisioningHistory opened;
    /** 그 기록을 열 때의 상세. */
    private String openedMeta;

    @BeforeEach
    void setUp() {
        ledger = new FlashLedger(recorder);
        given(recorder.openRunning(any(), any(), any(), any())).willAnswer(call -> {
            openedMeta = call.getArgument(3);
            opened = ProvisioningHistory.openRunning(call.getArgument(0), call.getArgument(1), call.getArgument(2), openedMeta);
            return opened;
        });
        timeoutPolicy = new FlashTimeoutPolicy(new MockEnvironment());
        confirmation = new FlashRequestConfirmation(timeoutPolicy, tokenRegistry);
        // 기본은 BMC 가 조회에 답하지 않는 상태다. 결과를 모르는 요청은 굽기 시한까지 기다린다.
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.undetermined());
        // E3-1 — 판정 · 주소 재발견은 Probe 로 옮겨졌다. mock 재발견을 실물 Probe 로 감싸면 행동은 종전과 같다.
        guard = new BmcIdentityGuard(new BmcIdentityProbe(rediscovery), timeoutPolicy, ledger, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger));
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.MATCHED);
        // 까닭을 함께 주는 확인은 인터페이스의 기본 구현을 탄다. 이 테스트들이 정해 둔 verifyIdentity 의 답을 그대로 감싼다.
        given(provider.checkIdentity(any(), any())).willCallRealMethod();
        given(tokenRegistry.issue(any(), any(), any())).willReturn(UUID.randomUUID());
        given(tokenRegistry.urlFor(any())).willReturn("http://server/api/pxe/v1/firmware/tok");
        given(powerService.reset(any(), any())).willReturn(PowerControlResult.sent(RedfishPowerState.OFF, "차단"));
    }

    // ---- 4행 착수 ------------------------------------------------------------

    @Test
    @DisplayName("착수 — 커서를 첫 축에 놓고 전원을 끈다(왕복은 phase 수준에서 한 번)")
    void begin_positionsCursorAndPowersOff() {
        ProvisioningProgress progress = started();
        FlashContext ctx = context(progress, List.of(), ready());

        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(ctx);

        assertThat(progress.getCurrentStep()).isEqualTo(ProvisioningPhaseStep.BIOS_UPDATING);
        verify(powerService).reset(any(), eq(RedfishResetType.FORCE_OFF));
    }

    @Test
    @DisplayName("HF59 · 착수 — 구울 펌웨어가 남았으면 전원 차단 줄이 굽는 동안 꺼 둔다고 적는다")
    void begin_powerOffLineSaysKeptOffWhileFlashing() {
        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(context(started(), List.of(), ready()));

        assertThat(powerOffMetas()).singleElement().asString()
                .contains(FlashLedger.POWER_OFF).contains(BeginFlashStep.POWER_OFF_FOR_FLASH);
    }

    @Test
    @DisplayName("HF59 · 착수 — 재시도에서 앞 시도가 모두 구웠으면 전원 차단 줄이 다시 켠다고 적는다")
    void begin_powerOffLineSaysPowerBackOnWhenNothingToFlash() {
        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(context(started(), closedBoth(), ready()));

        assertThat(powerOffMetas()).singleElement().asString()
                .contains(FlashLedger.POWER_OFF).contains(BeginFlashStep.POWER_OFF_FOR_RETURN)
                .doesNotContain("굽는 동안");
    }

    @Test
    @DisplayName("HF66 · 착수 — 재시도에서 BMC 가 남았으면 커서와 전원 차단 줄이 BMC 자리다(첫 축으로 되돌아가지 않는다)")
    void begin_retryWithBmcLeftStartsAtBmc() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);

        new BeginFlashStep(guard, progressRepository, powerService, ledger)
                .execute(context(progress, List.of(closed(FirmwareAxis.BIOS, "F29")), ready()));

        assertThat(progress.getCurrentStep()).isEqualTo(ProvisioningPhaseStep.BMC_UPDATING);
        assertThat(powerOffSteps()).containsExactly(ProvisioningPhaseStep.BMC_UPDATING);
    }

    @Test
    @DisplayName("HF66 · 착수 — 앞 시도가 모두 구운 재시도는 재시도가 남긴 커서의 축에 전원 차단 줄을 적는다")
    void begin_noFlashRetryStaysAtCursorAxis() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);

        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(context(progress, closedBoth(), ready()));

        assertThat(progress.getCurrentStep()).isEqualTo(ProvisioningPhaseStep.BMC_UPDATING);
        assertThat(powerOffSteps()).containsExactly(ProvisioningPhaseStep.BMC_UPDATING);
    }

    @Test
    @DisplayName("HF66 · 착수 — 처음 집행은 지금처럼 첫 축(BIOS) 자리에서 전원을 끈다")
    void begin_firstRunStartsAtFirstAxis() {
        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(context(started(), List.of(), ready()));

        assertThat(powerOffSteps()).containsExactly(ProvisioningPhaseStep.BIOS_UPDATING);
    }

    @Test
    @DisplayName("착수 — 신원이 다르면 전원 명령을 내지 않고 즉시 실패한다(남의 장비일 수 있다)")
    void begin_identityMismatchIssuesNothing() {
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.MISMATCHED);
        ProvisioningProgress progress = started();

        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(context(progress, List.of(), ready()));

        verify(powerService, never()).reset(any(), any());
        assertThat(progress.isFailed()).isTrue();
        assertThat(metaOf(ProvisioningStatus.FAILED)).contains(FlashLedger.IDENTITY_MISMATCH);
    }

    @Test
    @DisplayName("신원 도달 불가 — lease 에서 새 주소를 찾으면 갱신하고 이번 주기는 넘긴다")
    void identityUnreachable_rediscoversAddress() {
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.UNREACHABLE);
        given(rediscovery.currentAddressOf(any())).willReturn(Optional.of(IpAddressVO.of("10.10.0.77")));
        GuestServerDetail detail = detail();

        FlashContext ctx = new FlashContext(server(), started(), detail, List.of(), ready(), provider, T);
        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(ctx);

        assertThat(detail.getBmcIp()).isEqualTo(IpAddressVO.of("10.10.0.77"));
        verify(powerService, never()).reset(any(), any());
    }

    @Test
    @DisplayName("신원 도달 불가 — 새 주소도 없고 시한이 지나면 실패로 눕는다")
    void identityUnreachable_expiresIntoFailure() {
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.UNREACHABLE);
        given(rediscovery.currentAddressOf(any())).willReturn(Optional.empty());
        ProvisioningProgress progress = started();

        FlashContext ctx = context(progress, List.of(), ready());
        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(
                new FlashContext(ctx.server(), progress, ctx.detail(), List.of(), ready(), provider, T.plusHours(1)));

        assertThat(progress.isFailed()).isTrue();
        assertThat(metaOf(ProvisioningStatus.FAILED)).contains(FlashLedger.BMC_UNREACHABLE);
    }

    // ---- 5행 굽기 ------------------------------------------------------------

    @Test
    @DisplayName("굽기 — 판정이 SKIPPED 인 축은 굽지 않고 그 사실만 남긴다(나머지는 진행한다)")
    void flash_skippedAxisRecordsOnly() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        FirmwareResolution resolution = new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.NO_CANDIDATE),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc.ima_enc"));

        new FlashAxisStep(guard, ledger, events).execute(context(progress, List.of(), resolution));

        // 굽지 않는다는 것은 시작 기록을 열지 않고 굽기 요청도 넘기지 않는다는 뜻이다.
        verify(recorder, never()).openRunning(any(), any(), any(), any());
        verify(events, never()).publishEvent(any(Object.class));
        verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.BIOS_UPDATING),
                eq(ProvisioningStatus.SKIPPED), any(), any());
    }

    @Test
    @DisplayName("굽기 — BIOS 설정이 걸린 차단은 건너뛰지 않고 그 줄을 실패로 닫는다(문장은 원장에 그대로 남는다)")
    void flash_biosSettingBlockFailsInsteadOfSkipping() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        String sentence = "BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 정의서가 지정한 펌웨어가 승인되지 않았습니다.";

        new FlashAxisStep(guard, ledger, events).execute(context(progress, List.of(), biosSettingBlocked(sentence)));

        assertThat(progress.isFailed()).isTrue();
        // 굽지 않는다는 것은 시작 기록을 열지 않고 굽기 요청도 넘기지 않는다는 뜻이다.
        verify(recorder, never()).openRunning(any(), any(), any(), any());
        verify(events, never()).publishEvent(any(Object.class));
        verify(recorder, never()).recordInstant(any(), any(), eq(ProvisioningStatus.SKIPPED), any(), any());
        verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.BIOS_UPDATING),
                eq(ProvisioningStatus.FAILED), any(), any());
        // 판정이 지은 문장은 스스로 BIOS 를 말한다. 펌웨어 이름을 덧붙이지 않는다(HF48-3).
        assertThat(metaOf(ProvisioningStatus.FAILED)).contains(FlashLedger.RESOLVE_BLOCKED)
                .contains("\"detail\":\"" + sentence + "\"");
    }

    @Test
    @DisplayName("굽기 — 문장에 큰따옴표가 든 템플릿 이름이 있어도 실패 행의 메타는 유효한 JSON 이다")
    void flash_biosSettingBlockMetaSurvivesQuotedTemplateName() {
        String sentence = "BIOS 세팅 템플릿(표준 \"BIOS\")이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";

        new FlashAxisStep(guard, ledger, events)
                .execute(context(flashing(FirmwareAxis.BIOS), List.of(), biosSettingBlocked(sentence)));

        ProvisioningHistory row = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED, metaOf(ProvisioningStatus.FAILED), T);
        assertThat(row.displayNote()).isEqualTo(sentence);
        assertThat(row.flashFailureReason()).isEqualTo(FlashLedger.RESOLVE_BLOCKED);
    }

    @Test
    @DisplayName("굽기 — 종전의 차단 사유(서명 불일치)는 착수한 뒤에도 그 줄만 건너뛴다")
    void flash_legacyBlockedReasonStillSkips() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        FirmwareResolution resolution = new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.SIGNATURE_INVALID),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc.ima_enc"));

        new FlashAxisStep(guard, ledger, events).execute(context(progress, List.of(), resolution));

        assertThat(progress.isFailed()).isFalse();
        verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.BIOS_UPDATING),
                eq(ProvisioningStatus.SKIPPED), any(), any());
    }

    @Test
    @DisplayName("주기 — BIOS 설정이 걸린 차단으로 실패한 뒤에는 워커가 BMC 를 굽지 않는다")
    void cycle_afterBiosSettingBlockFailure_flashesNothing() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        FlashContext ctx = context(progress, List.of(), biosSettingBlocked("BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 펌웨어 파일을 찾을 수 없습니다."));

        runCycle(ctx);   // 5 행이 실패로 닫는다
        runCycle(ctx);   // 실패한 서버는 실행 창 밖이다

        assertThat(progress.isFailed()).isTrue();
        // 굽지 않는다는 것은 시작 기록을 열지 않고 굽기 요청도 넘기지 않는다는 뜻이다.
        verify(recorder, never()).openRunning(any(), any(), any(), any());
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("굽기 — 자원 대기 시한 만료로 실패했다가 재시도한 서버는 BIOS 부터 굽는다(시한 만료 행은 BIOS 굽기의 결과가 아니다)")
    void flash_afterHoldTtlRetry_flashesBiosFirst() {
        ProvisioningHistory expired = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED,
                ProvisioningHistory.holdTtlMeta("BIOS=BIOS_SETTING_BLOCKED BMC=13.06.27", java.time.Duration.ofHours(48)),
                T.minusMinutes(5));
        FlashContext ctx = context(flashing(FirmwareAxis.BIOS), List.of(expired), ready());

        assertThat(ctx.nextUntouchedAxis()).contains(FirmwareAxis.BIOS);
        new FlashAxisStep(guard, ledger, events).execute(ctx);

        // 굽기 요청을 넘긴 것이 한 번이고 그것이 BIOS 다. BMC 는 넘기지 않았다.
        assertThat(recordedStart().axis()).isEqualTo(FirmwareAxis.BIOS);
    }

    @Test
    @DisplayName("굽기 — 버전이 같아도 굽는다(2026-08-25 결정: 커스텀 이미지는 버전이 같아도 내용이 다르다)")
    void flash_burnsEvenWhenVersionMatches() {
        given(provider.readVersion(any(), eq(FirmwareAxis.BIOS))).willReturn(Optional.of("F29"));

        new FlashAxisStep(guard, ledger, events)
                .execute(context(flashing(FirmwareAxis.BIOS), List.of(), ready()));

        assertThat(recordedStart().axis()).isEqualTo(FirmwareAxis.BIOS);
    }

    @Test
    @DisplayName("굽기: 시작 기록에 목표를 적고 그 기록의 굽기 요청을 커밋 뒤로 넘긴다. 이 행은 요청을 보내지 않는다")
    void flash_recordsTheStartAndDefersTheRequest() {
        given(provider.readVersion(any(), eq(FirmwareAxis.BIOS))).willReturn(Optional.of("F27"));
        FlashContext ctx = context(flashing(FirmwareAxis.BIOS), List.of(), ready());

        new FlashAxisStep(guard, ledger, events).execute(ctx);

        org.mockito.InOrder order = inOrder(recorder, events);
        order.verify(recorder).openRunning(any(), eq(ProvisioningPhaseStep.BIOS_UPDATING), any(), any());
        order.verify(events).publishEvent(any(Object.class));
        assertThat(opened.flashTargetVersion()).isEqualTo("F29");
        // 작업 경로는 요청이 받아들여진 뒤에 적힌다. 여는 때에는 비어 있다.
        assertThat(opened.flashTaskPath()).isEmpty();
        FlashStartRecordedEvent recorded = recordedStart();
        assertThat(recorded.historyId()).isEqualTo(opened.getId());
        assertThat(recorded.guestServerId()).isEqualTo(ctx.server().getId());
        assertThat(recorded.provider()).isSameAs(provider);
        assertThat(recorded.target()).isEqualTo(ctx.target());
        assertThat(recorded.imagePath()).isEqualTo(java.nio.file.Path.of("/opt/fw/bios/image.RBU"));
        // 요청과 토큰은 시작 기록이 커밋된 뒤의 몫이다. 이 행은 손대지 않는다.
        verify(provider, never()).startFlash(any(), any(), any());
        verify(tokenRegistry, never()).issue(any(), any(), any());
    }

    @Test
    @DisplayName("굽기: 이름에 큰따옴표가 든 펌웨어도 읽을 수 있는 시작 기록을 남긴다")
    void flash_quotedResourceNameLeavesReadableStartRow() {
        FirmwareResolution quoted = new FirmwareResolution(
                AxisResolution.selected(1L, "BIOS \"시험판\"", "F29", "/opt/fw/bios/image.RBU"),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc/image.ima_enc"));

        new FlashAxisStep(guard, ledger, events)
                .execute(context(flashing(FirmwareAxis.BIOS), List.of(), quoted));

        // DB 의 그 칸은 JSON 만 받는다.
        assertThat(new tools.jackson.databind.ObjectMapper().readTree(openedMeta).isObject()).isTrue();
        assertThat(opened.flashResourceName()).isEqualTo("BIOS \"시험판\"");
    }

    @Test
    @DisplayName("굽기: 시작 기록을 열지 못하면 굽기 요청을 넘기지 않는다")
    void flash_unsavedRecordDefersNoRequest() {
        given(recorder.openRunning(any(), any(), any(), any()))
                .willThrow(new org.springframework.dao.DataIntegrityViolationException("CONSTRAINT `provisioning_history.status_meta` failed"));

        assertThatThrownBy(() -> new FlashAxisStep(guard, ledger, events)
                .execute(context(flashing(FirmwareAxis.BIOS), List.of(), ready())))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);

        verify(events, never()).publishEvent(any(Object.class));
    }

    // ---- 2행 폴링 ------------------------------------------------------------

    @Test
    @DisplayName("폴링: 작업 경로가 없는 열린 기록은 요청의 결과를 모르는 기록이다. 굽기 시한 안에서는 열어 둔 채 아무것도 보내지 않는다")
    void poll_unsettledStartRowWaitsWithinTheLimit() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory unsettled = unsettledStartRow();

        // 시작한 지 14 분이다. BIOS 의 굽기 시한은 15 분이다.
        FlashContext waiting = new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), provider,
                T.plusMinutes(14));
        runCycle(waiting);

        // 굽는 중일 수 있다. 기록을 열어 두면 서버가 굽는 창에 머물러 전원과 회수의 잠금이 이어진다.
        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(progress.isFailed()).isFalse();
        assertThat(progress.isDisruptionBlocked()).isTrue();
        verify(tokenRegistry, never()).revoke(any(), any());
        verify(events, never()).publishEvent(any(Object.class));
        verify(recorder, never()).openRunning(any(), any(), any(), any());
        verify(provider, never()).pollTask(any(), any());
        // 화면의 마지막 확인 줄이 지금 무엇을 기다리는지 말한다.
        assertThat(observations.latestOf(waiting.server().getId())).isPresent()
                .get().extracting(com.example.serverprovision.execution.engine.WorkerObservations.Observation::note)
                .isEqualTo("BMC 가 굽기를 시작했는지 확인하고 있습니다.");
    }

    @Test
    @DisplayName("폴링: 응답을 받지 못한 요청이라도 BMC 에 진행 중인 갱신 Task 가 있으면 그 경로를 적고, 다음 주기부터 그 경로로 읽는다")
    void poll_unansweredRequestResumesWithTheActiveTask() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory unsettled = unsettledStartRow();
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.found("/redfish/v1/TaskService/Tasks/7"));
        given(provider.pollTask(any(), eq("/redfish/v1/TaskService/Tasks/7"))).willReturn(FlashTaskState.COMPLETED);

        runCycle(new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), provider, T.plusSeconds(10)));

        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(unsettled.flashTaskPath()).isEqualTo("/redfish/v1/TaskService/Tasks/7");
        assertThat(progress.isFailed()).isFalse();
        // BMC 가 이미지를 당겨 가는 중일 수 있다. 토큰은 굽기가 끝날 때 거둔다.
        verify(tokenRegistry, never()).revoke(any(), any());

        runCycle(new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), provider, T.plusSeconds(20)));

        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.SUCCEEDED);
        verify(tokenRegistry).revoke(any(), eq(FirmwareAxis.BIOS));
    }

    @Test
    @DisplayName("폴링: 접수 확인 창이 지났고 진행 중인 Task 가 없고 BMC 가 이미지를 당겨 가지 않았으면 굽지 못한 실패로 닫는다")
    void poll_unansweredRequestIsClosedAsNotStarted() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory unsettled = unsettledStartRow();
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.noneActive());
        given(tokenRegistry.revokeIfNeverPulled(any(), eq(FirmwareAxis.BIOS))).willReturn(true);

        // 접수 확인 창은 3 분이다.
        runCycle(new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), provider, T.plusMinutes(4)));

        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        // 굽기 기록, 이 사유 코드, 작업 경로 없음의 조합이 굽지 못한 실패다.
        assertThat(unsettled.flashFailureReason()).isEqualTo(FlashLedger.FLASH_EXCEPTION);
        assertThat(unsettled.flashTaskPath()).isNullOrEmpty();
        assertThat(unsettled.flashDetail()).isEqualTo("굽기 요청의 응답을 받지 못했고 BMC 가 굽기를 시작하지 않았습니다.");
        assertThat(unsettled.flashResourceName()).isEqualTo("MS73-HB1 BIOS");
        assertThat(progress.isFailed()).isTrue();
        // '당겨 간 적 없음' 을 확인하는 그 자리에서 토큰을 거둔다. 따로 거두는 호출을 두지 않는다.
        verify(tokenRegistry).revokeIfNeverPulled(any(), eq(FirmwareAxis.BIOS));
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("폴링: 진행 중인 Task 가 없어도 접수 확인 창 안에서는 닫지 않는다. BMC 가 늦게 시작할 수 있어 토큰도 거두지 않는다")
    void poll_noActiveTaskWithinTheConfirmWindowWaits() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory unsettled = unsettledStartRow();
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.noneActive());
        given(tokenRegistry.revokeIfNeverPulled(any(), eq(FirmwareAxis.BIOS))).willReturn(true);

        runCycle(new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), provider, T.plusMinutes(2)));

        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(progress.isDisruptionBlocked()).isTrue();
        verify(tokenRegistry, never()).revoke(any(), any());
        verify(tokenRegistry, never()).revokeIfNeverPulled(any(), any());
    }

    @Test
    @DisplayName("폴링: 첫 주기에 Task 가 아직 없어 기다렸더라도, 다음 주기에 BMC 가 Task 를 만들었으면 그 경로로 이어 읽는다")
    void poll_taskAppearingLaterIsResumed() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory unsettled = unsettledStartRow();
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.noneActive(),
                FlashTaskLookup.found("/redfish/v1/TaskService/Tasks/7"));

        runCycle(new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), provider, T.plusSeconds(10)));
        assertThat(unsettled.flashTaskPath()).isNullOrEmpty();
        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);

        runCycle(new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), provider, T.plusSeconds(20)));
        assertThat(unsettled.flashTaskPath()).isEqualTo("/redfish/v1/TaskService/Tasks/7");
        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(progress.isFailed()).isFalse();
    }

    @Test
    @DisplayName("폴링: BMC 가 이미지를 당겨 갔으면 진행 중인 Task 가 없어도 굽지 못한 실패로 닫지 않는다. 이미 다 구웠을 수 있다")
    void poll_pulledImageIsNeverClosedAsNotStarted() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory unsettled = unsettledStartRow();
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.noneActive());
        given(tokenRegistry.revokeIfNeverPulled(any(), eq(FirmwareAxis.BIOS))).willReturn(false);

        runCycle(new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), provider, T.plusMinutes(4)));

        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(progress.isDisruptionBlocked()).isTrue();
    }

    @Test
    @DisplayName("폴링: 굽기 제공자가 없으면 물어볼 곳이 없다. 닫지 않고 굽기 시한까지 기다린다")
    void poll_unsettledStartRowWithoutProviderWaits() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory unsettled = unsettledStartRow();
        given(tokenRegistry.revokeIfNeverPulled(any(), eq(FirmwareAxis.BIOS))).willReturn(true);

        runCycle(new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), null, T.plusMinutes(4)));

        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        verify(tokenRegistry, never()).revokeIfNeverPulled(any(), any());
    }

    @Test
    @DisplayName("폴링: 결과를 모르는 기록은 굽기 시한이 지나면 실패로 닫는다. 다시 보내지 않는다")
    void poll_unsettledStartRowIsClosedAfterTheLimit() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory unsettled = unsettledStartRow();

        runCycle(new FlashContext(server(), progress, detail(), List.of(unsettled), ready(), provider, T.plusMinutes(16)));

        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(unsettled.flashFailureReason()).isEqualTo(FlashLedger.FLASH_UNSETTLED);
        assertThat(unsettled.flashDetail()).isEqualTo("굽기 요청이 BMC 에 전달됐는지 확인하지 못했습니다. BMC 가 아직 굽는 중일 수 있으므로 BMC 에서 굽기가 끝났는지 먼저 확인해야 합니다.");
        assertThat(unsettled.flashResourceName()).isEqualTo("MS73-HB1 BIOS");
        assertThat(progress.isFailed()).isTrue();
        verify(tokenRegistry).revoke(any(), eq(FirmwareAxis.BIOS));
        // 굽는 중일 수 있는 BMC 에 같은 요청을 다시 넘기지 않는다. 작업 경로가 없으니 진행도 읽지 않는다.
        verify(events, never()).publishEvent(any(Object.class));
        verify(recorder, never()).openRunning(any(), any(), any(), any());
        verify(provider, never()).pollTask(any(), any());
        // 굽기 시한이 지나면 BMC 를 더 조회하지 않는다.
        verify(provider, never()).findActiveFlashTask(any());
    }

    @Test
    @DisplayName("폴링 — Completed 면 그 축만 닫고 phase 는 계속된다(축은 따로 성패한다)")
    void poll_completedClosesAxisOnly() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory row = openFlashRow(FirmwareAxis.BIOS);
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.COMPLETED);
        FlashContext ctx = context(progress, List.of(row), ready());
        progressBoard.note(ctx.server().getId(), new com.example.serverprovision.execution.engine.firmware.FlashProgress(90, "Flashing", "BIOS"));

        new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, observations, progressBoard, confirmation, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger)).execute(ctx);

        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.SUCCEEDED);
        assertThat(progress.isFailed()).isFalse();
        // 굽기가 끝났으니 파일을 더 열어 둘 이유가 없다(CP5 F-3).
        verify(tokenRegistry).revoke(any(), eq(FirmwareAxis.BIOS));
        assertThat(progressBoard.latestOf(ctx.server().getId())).isEmpty();   // 종결이면 막대 재료도 지운다(2026-09-17)
        // 무엇을 구웠는지는 지워지지 않는다 — 반영 확인이 대조할 기준이다(CP5 F-1).
        assertThat(row.flashTargetVersion()).isEqualTo("F29");
    }

    @Test
    @DisplayName("HF48-1 폴링 — BMC 가 오류로 답해 상태를 읽지 못하면 닫지 않고 기다리되 닿은 것으로 적는다")
    void poll_unreadableWaitsButCountsAsReached() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory row = openFlashRow(FirmwareAxis.BIOS);
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.UNREADABLE);
        FlashContext ctx = context(progress, List.of(row), ready());

        new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, observations, progressBoard, confirmation, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger)).execute(ctx);

        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(progress.isFailed()).isFalse();
        assertThat(contactBoard.of(ctx.server().getId())).get()
                .satisfies(contact -> {
                    assertThat(contact.consecutiveFailures()).isZero();
                    assertThat(contact.lastReachedAt()).isNotNull();
                });
    }

    @Test
    @DisplayName("폴링 — 굽는 중이면 AMI 진행률을 관측 줄에 붙인다(2026-09-17 · 'BIOS 37% (Flashing)')")
    void poll_runningNotesProgress() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory row = openFlashRow(FirmwareAxis.BIOS);
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.RUNNING);
        given(provider.pollProgress(any())).willReturn(java.util.Optional.of(
                new com.example.serverprovision.execution.engine.firmware.FlashProgress(37, "Flashing", "BIOS")));

        FlashContext ctx = context(progress, List.of(row), ready());
        new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, observations, progressBoard, confirmation, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger)).execute(ctx);

        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(observations.latestOf(ctx.server().getId())).isPresent()
                .get().extracting(com.example.serverprovision.execution.engine.WorkerObservations.Observation::note)
                .asString().contains("굽는 중").contains("BIOS 37% (Flashing)");
        // 축 줄의 막대 재료 — 게시판에 마지막 진행률이 남는다(2026-09-17).
        assertThat(progressBoard.latestOf(ctx.server().getId())).isPresent()
                .get().extracting(com.example.serverprovision.execution.engine.firmware.FlashProgress::percent).isEqualTo(37);
    }

    @Test
    @DisplayName("폴링 — Exception 이면 그 축을 실패로 닫고 phase 도 실패한다")
    void poll_exceptionFailsPhase() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory row = openFlashRow(FirmwareAxis.BIOS);
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.FAILED);

        new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, observations, progressBoard, confirmation, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger)).execute(context(progress, List.of(row), ready()));

        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(row.getStatusMeta()).contains(FlashLedger.FLASH_EXCEPTION);
        assertThat(progress.isFailed()).isTrue();
    }

    @Test
    @DisplayName("폴링 — 응답 없음은 즉시 실패가 아니다(BMC 재기동 구간을 정상 완료로 되돌리지 않는다)")
    void poll_unreachableWithinLimitHolds() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory row = openFlashRow(FirmwareAxis.BIOS);
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.UNREACHABLE);

        new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, observations, progressBoard, confirmation, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger)).execute(context(progress, List.of(row), ready()));

        assertThat(row.getFinishedAt()).isNull();
        assertThat(progress.isFailed()).isFalse();
    }

    @Test
    @DisplayName("폴링 — 시한을 넘긴 응답 없음은 bmc-unreachable 로 눕는다(굽다 난 시한 초과와 어휘가 다르다)")
    void poll_unreachableBeyondLimitFails() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        ProvisioningHistory row = openFlashRow(FirmwareAxis.BIOS);
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.UNREACHABLE);

        FlashContext late = new FlashContext(server(), progress, detail(), List.of(row), ready(), provider,
                T.plusMinutes(16));   // BIOS 기본 시한 15분
        new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, observations, progressBoard, confirmation, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger)).execute(late);

        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(row.getStatusMeta()).contains(FlashLedger.BMC_UNREACHABLE);
    }

    // ---- 6행 전원 · 8행 확인 --------------------------------------------------

    @Test
    @DisplayName("전원 — 이미 켜져 있으면 다시 넣지 않는다(멱등이라 별도 표시가 필요 없다)")
    void powerOn_idempotent() {
        given(powerService.powerState(any())).willReturn(PowerControlResult.sent(RedfishPowerState.ON, "ON"));

        new PowerOnStep(guard, powerService, timeoutPolicy, ledger)
                .execute(context(flashing(FirmwareAxis.BMC), closedBoth(), ready()));

        verify(powerService, never()).powerOnAndVerify(any());
    }

    @Test
    @DisplayName("전원 — 복귀 시한을 넘기면 커서 자리에 return-timeout 으로 눕는다")
    void powerOn_returnTimeout() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        FlashContext late = new FlashContext(server(), progress, detail(), closedBoth(), ready(), provider,
                T.plusMinutes(30));   // 복귀 시한 20분

        new PowerOnStep(guard, powerService, timeoutPolicy, ledger).execute(late);

        assertThat(progress.isFailed()).isTrue();
        assertThat(metaOf(ProvisioningStatus.FAILED)).contains(FlashLedger.RETURN_TIMEOUT)
                // 재사용 서버는 디스크의 OS 로 올라가 이 실패가 난다. 확인할 자리를 사유가 말한다.
                .contains("전원을 켠 뒤 시한 안에 서버가 돌아오지 않았습니다.")
                .contains("부팅 순서에서 PXE 부팅이 디스크보다 앞서는지 확인해야 합니다.");
    }

    @Test
    @DisplayName("HF48-2 복귀 기점: 전원을 다시 켜도 기점은 첫 전원 투입에 머문다. 둘째 투입이 시한을 뒤로 밀지 않는다")
    void returnWaitSince_staysAtTheFirstPowerOn() {
        java.util.List<ProvisioningHistory> rows = new java.util.ArrayList<>(closedBoth());
        rows.add(powerOnAt(T.plusMinutes(9)));
        rows.add(powerOnAt(T.plusMinutes(15)));
        rows.add(powerOnAt(T.plusMinutes(27)));
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        FlashContext beforeLimit = new FlashContext(server(), progress, detail(), rows, ready(), provider, T.plusMinutes(28));

        assertThat(beforeLimit.returnWaitSince()).isEqualTo(T.plusMinutes(9));

        // 첫 투입에서 20 분이 지나면, 방금 다시 켰어도 복귀 시한 실패로 닫는다.
        FlashContext afterLimit = new FlashContext(server(), progress, detail(), rows, ready(), provider, T.plusMinutes(30));
        new PowerOnStep(guard, powerService, timeoutPolicy, ledger).execute(afterLimit);

        assertThat(progress.isFailed()).isTrue();
        assertThat(metaOf(ProvisioningStatus.FAILED)).contains(FlashLedger.RETURN_TIMEOUT);
        verify(powerService, never()).powerOnAndVerify(any());
    }

    @Test
    @DisplayName("HF48-2 복귀 기점: 전원 투입이 아직 없으면 마지막 굽기 결과가 닫힌 시각이고, 단계 사건 기록은 밑 시각에 들지 않는다")
    void returnWaitSince_withoutPowerOnIsTheLastAxisResult() {
        java.util.List<ProvisioningHistory> rows = new java.util.ArrayList<>(closedBoth());
        // 굽기 결과가 아닌 기록(전원 차단)이 더 늦게 적혀 있어도 기점을 옮기지 않는다.
        rows.add(ProvisioningHistory.instant(server(), FirmwareAxis.BIOS.getStep(), ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.POWER_OFF, "차단"), T.plusMinutes(5)));
        FlashContext ctx = new FlashContext(server(), flashing(FirmwareAxis.BMC), detail(), rows, ready(), provider, T.plusMinutes(6));

        assertThat(ctx.returnWaitSince()).isEqualTo(T.plusMinutes(1));
    }

    @Test
    @DisplayName("HF48-2 복귀 기점: 재시도한 뒤에는 앞 시도의 전원 투입이 아니라 재시도 시각부터다")
    void returnWaitSince_afterRetryIgnoresEarlierPowerOn() {
        java.util.List<ProvisioningHistory> rows = new java.util.ArrayList<>(closedBoth());
        rows.add(powerOnAt(T.plusMinutes(9)));
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        progress.markFailed(T.plusMinutes(29));
        progress.clearFailed(T.plusMinutes(40));
        FlashContext ctx = new FlashContext(server(), progress, detail(), rows, ready(), provider, T.plusMinutes(41));

        assertThat(ctx.returnWaitSince()).isEqualTo(T.plusMinutes(40));
    }

    private static ProvisioningHistory powerOnAt(LocalDateTime at) {
        return ProvisioningHistory.instant(server(), FirmwareAxis.BMC.getStep(), ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.POWER_ON, "투입"), at);
    }

    // ---- HF48-2 — 워커가 자원 대기의 사다리를 집행한다 -----------------------------

    private com.example.serverprovision.execution.engine.boot.PhaseEntryGate gateWith(com.example.serverprovision.execution.engine.phase.PhaseReadiness verdict) {
        var executor = org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.phase.ProvisioningPhaseExecutor.class);
        given(executor.phase()).willReturn(com.example.serverprovision.execution.enums.ProvisioningPhase.FIRMWARE_UPDATING);
        given(executor.readiness(any(), any())).willReturn(verdict);
        return new com.example.serverprovision.execution.engine.boot.PhaseEntryGate(new com.example.serverprovision.execution.engine.phase.PhaseExecutorRegistry(List.of(executor)),
                org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.phase.PhaseHalter.class), recorder,
                new com.example.serverprovision.execution.engine.phase.HoldTtlPolicy(java.time.Duration.ofHours(48)));
    }

    private static com.example.serverprovision.execution.engine.phase.PhaseReadiness shortage() {
        return com.example.serverprovision.execution.engine.phase.PhaseReadiness.of(
                com.example.serverprovision.execution.engine.phase.ReadinessGrade.BLOCKED,
                List.of("BMC: 무결성 표식이 없습니다"), "BMC=MARKER_MISSING");
    }

    private static FirmwareResolution blockedResolution() {
        return new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.DISABLED, "건너뜁니다."),
                AxisResolution.of(FirmwareAxisReason.MARKER_MISSING, "표식이 없습니다."));
    }

    @Test
    @DisplayName("HF48-2 자원이 막힌 착수 전 서버: 서버가 물어 오지 않아도 이 행이 자원 대기로 들인다")
    void skipUnready_entersHoldWithoutBoot() {
        ProvisioningProgress progress = started();
        FlashContext ctx = context(progress, List.of(), blockedResolution());
        SkipUnreadyStep step = new SkipUnreadyStep(gateWith(shortage()));

        assertThat(step.matches(ctx)).isTrue();
        step.execute(ctx);

        assertThat(progress.isHolding()).isTrue();
        assertThat(progress.getLastTransitionAt()).isEqualTo(T);   // 대기 시한이 지금부터 돈다
    }

    @Test
    @DisplayName("HF48-2 자원 대기 중 자원이 돌아오면 워커의 주기가 대기를 풀고, 다음 주기에 착수 행이 맞는다")
    void skipUnready_resumesWhenResourcesReturn() {
        ProvisioningProgress progress = started();
        progress.holdForShortage(T);
        FlashContext holding = new FlashContext(server(), progress, detail(), List.of(), ready(), provider, T.plusMinutes(3));
        SkipUnreadyStep step = new SkipUnreadyStep(gateWith(com.example.serverprovision.execution.engine.phase.PhaseReadiness.ready()));

        assertThat(step.matches(holding)).isTrue();
        step.execute(holding);

        assertThat(progress.isHolding()).isFalse();
        // 같은 주기에는 착수하지 않는다. 다음 주기의 판정에서 이 행은 맞지 않고 착수 행이 맞는다.
        FlashContext next = new FlashContext(server(), progress, detail(), List.of(), ready(), provider, T.plusMinutes(3).plusSeconds(10));
        assertThat(step.matches(next)).isFalse();
        assertThat(new BeginFlashStep(guard, progressRepository, powerService, ledger).matches(next)).isTrue();
    }

    @Test
    @DisplayName("HF48-2 자원 대기의 시한이 지나면 서버가 물어 오지 않아도 워커의 주기가 실패로 닫고 원장에 시한 만료를 남긴다")
    void skipUnready_expiresHoldWithoutBoot() {
        ProvisioningProgress progress = started();
        progress.holdForShortage(T);
        FlashContext late = new FlashContext(server(), progress, detail(), List.of(), blockedResolution(), provider, T.plusHours(49));

        new SkipUnreadyStep(gateWith(shortage())).execute(late);

        assertThat(progress.isFailed()).isTrue();
        assertThat(metaOf(ProvisioningStatus.FAILED)).contains(ProvisioningHistory.HOLD_TTL_ORIGIN);
    }

    @Test
    @DisplayName("HF48-2 굽기 수단이 없고 자원은 준비된 서버: 이 행이 받지만 게이트가 준비됨으로 보아 아무것도 바뀌지 않는다")
    void skipUnready_withoutProviderAndReadyChangesNothing() {
        ProvisioningProgress progress = started();
        FlashContext ctx = new FlashContext(server(), progress, detail(), List.of(), ready(), null, T);
        SkipUnreadyStep step = new SkipUnreadyStep(gateWith(com.example.serverprovision.execution.engine.phase.PhaseReadiness.ready()));

        assertThat(step.matches(ctx)).isTrue();
        step.execute(ctx);

        assertThat(progress.isHolding()).isFalse();
        assertThat(progress.isFailed()).isFalse();
    }

    @Test
    @DisplayName("HF48-2 굽기 수단이 없어도 자원이 막혔으면 자원 대기로 들어간다. 게이트의 준비도는 굽기 수단을 보지 않는다")
    void skipUnready_withoutProviderButShortageEntersHold() {
        ProvisioningProgress progress = started();
        FlashContext ctx = new FlashContext(server(), progress, detail(), List.of(), blockedResolution(), null, T);

        new SkipUnreadyStep(gateWith(shortage())).execute(ctx);

        assertThat(progress.isHolding()).isTrue();
    }

    /** 워커의 한 주기를 실제 게이트로 돈다. 처음 맞는 행 하나만 실행하고 그 행을 돌려준다. */
    private FlashStep cycleWithGate(FlashContext ctx, com.example.serverprovision.execution.engine.boot.PhaseEntryGate gate) {
        var matched = new FlashStepRegistry(List.of(
                new SkipOutOfWindowStep(),
                new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, observations, progressBoard, confirmation, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger)),
                new SkipUnreadyStep(gate),
                new BeginFlashStep(guard, progressRepository, powerService, ledger),
                new FlashAxisStep(guard, ledger, events),
                new PowerOnStep(guard, powerService, timeoutPolicy, ledger),
                new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware))).firstMatching(ctx);
        matched.ifPresent(found -> found.execute(ctx));
        return matched.orElse(null);
    }

    @Test
    @DisplayName("HF48-2 주기 단위: 자원이 막힌 서버의 주기는 대기로 들이기만 하고 BMC 와 전원을 건드리지 않는다. 자원이 돌아온 주기는 풀기만 하고, 그다음 주기에 착수한다")
    void cycle_holdThenResumeThenBeginAcrossThreeCycles() {
        given(powerService.reset(any(), any())).willReturn(PowerControlResult.sent(RedfishPowerState.OFF, "차단"));
        ProvisioningProgress progress = started();

        // 주기 1: 자원이 막혀 있다. 대기로 들어간다.
        FlashContext blocked = new FlashContext(server(), progress, detail(), List.of(), blockedResolution(), provider, T);
        assertThat(cycleWithGate(blocked, gateWith(shortage()))).isInstanceOf(SkipUnreadyStep.class);
        assertThat(progress.isHolding()).isTrue();
        verify(provider, never()).checkIdentity(any(), any());
        verify(powerService, never()).reset(any(), any());

        // 주기 2: 자원이 돌아왔다. 대기를 풀기만 한다. 같은 주기에 착수하지 않는다.
        FlashContext back = new FlashContext(server(), progress, detail(), List.of(), ready(), provider, T.plusSeconds(10));
        assertThat(cycleWithGate(back, gateWith(com.example.serverprovision.execution.engine.phase.PhaseReadiness.ready()))).isInstanceOf(SkipUnreadyStep.class);
        assertThat(progress.isHolding()).isFalse();
        assertThat(progress.getMotion()).isEqualTo(com.example.serverprovision.execution.enums.ProvisioningMotion.AWAITING_BOOT);
        verify(powerService, never()).reset(any(), any());

        // 주기 3: 착수 행이 맞아 신원을 확인하고 전원을 끊는다.
        FlashContext next = new FlashContext(server(), progress, detail(), List.of(), ready(), provider, T.plusSeconds(20));
        assertThat(cycleWithGate(next, gateWith(com.example.serverprovision.execution.engine.phase.PhaseReadiness.ready()))).isInstanceOf(BeginFlashStep.class);
        verify(powerService).reset(any(), eq(RedfishResetType.FORCE_OFF));
        assertThat(progress.getMotion()).isEqualTo(com.example.serverprovision.execution.enums.ProvisioningMotion.STEP_RUNNING);
    }

    @Test
    @DisplayName("HF48-2 복귀 기점: 운영자의 실패 전환과 대기 시한 만료 기록도 밑 시각에 들지 않는다")
    void returnWaitSince_ignoresOperatorAndHoldTtlRows() {
        java.util.List<ProvisioningHistory> rows = new java.util.ArrayList<>(closedBoth());
        rows.add(ProvisioningHistory.instant(server(), FirmwareAxis.BMC.getStep(), ProvisioningStatus.FAILED,
                ProvisioningHistory.OPERATOR_ORIGIN_META, T.plusMinutes(4)));
        rows.add(ProvisioningHistory.instant(server(), FirmwareAxis.BMC.getStep(), ProvisioningStatus.FAILED,
                ProvisioningHistory.holdTtlMeta("BMC=MARKER_MISSING", java.time.Duration.ofHours(48)), T.plusMinutes(5)));
        FlashContext ctx = new FlashContext(server(), flashing(FirmwareAxis.BMC), detail(), rows, ready(), provider, T.plusMinutes(6));

        assertThat(ctx.returnWaitSince()).isEqualTo(T.plusMinutes(1));
    }

    @Test
    @DisplayName("확인 — 축마다 원장에 적힌 목표와 대조하고, 전부 맞으면 전진한다")
    void verify_allMatchAdvances() {
        given(provider.readVersion(any(), eq(FirmwareAxis.BIOS))).willReturn(Optional.of("F29"));
        given(provider.readVersion(any(), eq(FirmwareAxis.BMC))).willReturn(Optional.of("13.06.27"));
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);

        new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware)
                .execute(context(progress, closedWithTargets(), ready()));

        verify(cursorAdvancer).advanceOrComplete(eq(progress), any(), any());
    }

    @Test
    @DisplayName("HF66 · 확인 — 전부 맞으면 장비에서 읽은 버전을 그대로 서버 정보에 적는다")
    void verify_allMatchRecordsReadVersions() {
        given(provider.readVersion(any(), eq(FirmwareAxis.BIOS))).willReturn(Optional.of("f29"));
        given(provider.readVersion(any(), eq(FirmwareAxis.BMC))).willReturn(Optional.of("13.06.27"));

        new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware)
                .execute(context(flashing(FirmwareAxis.BMC), closedWithTargets(), ready()));

        verify(installedFirmware).record(any(), eq(java.util.Map.of(FirmwareAxis.BIOS, "f29", FirmwareAxis.BMC, "13.06.27")));
    }

    @Test
    @DisplayName("HF66 · 확인 — 구운 축만 적는다(BMC 를 건너뛰었으면 BIOS 하나)")
    void verify_recordsOnlyFlashedAxes() {
        given(provider.readVersion(any(), eq(FirmwareAxis.BIOS))).willReturn(Optional.of("F29"));

        new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware)
                .execute(context(flashing(FirmwareAxis.BMC), List.of(closed(FirmwareAxis.BIOS, "F29"), skipped(FirmwareAxis.BMC)), ready()));

        verify(installedFirmware).record(any(), eq(java.util.Map.of(FirmwareAxis.BIOS, "F29")));
    }

    @Test
    @DisplayName("HF66 · 확인 — 반영이 어긋나면 서버 정보를 바꾸지 않는다")
    void verify_mismatchRecordsNothing() {
        given(provider.readVersion(any(), eq(FirmwareAxis.BIOS))).willReturn(Optional.of("F27"));

        new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware)
                .execute(context(flashing(FirmwareAxis.BMC), closedWithTargets(), ready()));

        verify(installedFirmware, never()).record(any(), any());
    }

    @Test
    @DisplayName("확인 — 반영이 어긋나면 그 축에 두 번째 행을 남긴다(전송 완료 사실을 지우지 않는다)")
    void verify_mismatchAppendsSecondRow() {
        given(provider.readVersion(any(), eq(FirmwareAxis.BIOS))).willReturn(Optional.of("F27"));
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);

        new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware)
                .execute(context(progress, closedWithTargets(), ready()));

        verify(cursorAdvancer, never()).advanceOrComplete(any(), any(), any());
        assertThat(progress.isFailed()).isTrue();
        assertThat(metaOf(ProvisioningStatus.FAILED)).contains(FlashLedger.VERIFY_MISMATCH);
    }

    @Test
    @DisplayName("확인 — 신원이 다르면 인벤토리를 읽지 않는다(잘못된 값으로 성공을 선언하지 않는다)")
    void verify_identityMismatchReadsNothing() {
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.MISMATCHED);

        new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware)
                .execute(context(flashing(FirmwareAxis.BMC), closedWithTargets(), ready()));

        verify(provider, never()).readVersion(any(), any());
        verify(cursorAdvancer, never()).advanceOrComplete(any(), any(), any());
    }

    // ---- 결손 대기 중에는 워커가 손대지 않는다 -----------------------------------

    @Test
    @DisplayName("결손 대기 — 한 축이 차단이고 다른 축이 선택이어도 워커 주기는 커서 · 원장 · 전원 · 굽기 요청을 건드리지 않는다")
    void holding_cycleTouchesNothing() {
        ProvisioningProgress progress = started();
        progress.holdForShortage(T);
        FirmwareResolution biosBlockedBmcSelected = new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.SIGNATURE_INVALID),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc.ima_enc"));
        FlashContext ctx = new FlashContext(server(), progress, detail(), List.of(), biosBlockedBmcSelected,
                provider, T.plusSeconds(10));

        runCycle(ctx);

        assertThat(progress.isHolding()).isTrue();
        assertThat(progress.getLastTransitionAt()).isEqualTo(T);   // 대기 시한의 기점은 대기에 들어간 시각 그대로다
        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
        verify(powerService, never()).reset(any(), any());
        verify(recorder, never()).openRunning(any(), any(), any(), any());
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("결손 대기 해소 — 게이트가 대기를 푼 뒤의 주기에서 착수하고, 굽기보다 전원 차단이 먼저다")
    void resumedFromHold_beginsWithPowerOff() {
        ProvisioningProgress progress = started();
        progress.holdForShortage(T);
        progress.resumeFromHold(T.plusSeconds(30));
        FlashContext ctx = new FlashContext(server(), progress, detail(), List.of(), ready(), provider,
                T.plusSeconds(40));

        runCycle(ctx);

        verify(powerService).reset(any(), eq(RedfishResetType.FORCE_OFF));
        verify(events, never()).publishEvent(any(Object.class));   // 굽기 요청은 다음 주기의 5행이 넘긴다
    }

    /** 굽기 시작 기록은 남았는데 작업 경로가 적히지 않은 기록. 요청의 결과를 모른다. */
    private static ProvisioningHistory unsettledStartRow() {
        return ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("MS73-HB1 BIOS", "F29", 1L, null));
    }

    /** 굽기 행이 커밋 뒤로 넘긴 굽기 요청. 한 번만 넘겼어야 한다. */
    private FlashStartRecordedEvent recordedStart() {
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(event.capture());
        return (FlashStartRecordedEvent) event.getValue();
    }

    /** 워커의 한 주기 — 실제 행 일곱 개를 순서대로 물어 처음 맞는 행을 실행한다. */
    private void runCycle(FlashContext ctx) {
        new FlashStepRegistry(List.of(
                new SkipOutOfWindowStep(),
                new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, observations, progressBoard, confirmation, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger)),
                new SkipUnreadyStep(org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.boot.PhaseEntryGate.class)),
                new BeginFlashStep(guard, progressRepository, powerService, ledger),
                new FlashAxisStep(guard, ledger, events),
                new PowerOnStep(guard, powerService, timeoutPolicy, ledger),
                new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware)))
                .firstMatching(ctx).ifPresent(step -> step.execute(ctx));
    }

    // ---- 픽스처 --------------------------------------------------------------

    private String metaOf(ProvisioningStatus status) {
        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder).recordInstant(any(), any(), eq(status), meta.capture(), any());
        return meta.getValue();
    }

    /** 원장에 남은 전원 차단 줄의 상세들. 신원 확인의 접촉 줄과 섞이지 않게 사유 코드로 고른다. */
    private List<String> powerOffMetas() {
        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder, org.mockito.Mockito.atLeastOnce())
                .recordInstant(any(), any(), eq(ProvisioningStatus.SUCCEEDED), meta.capture(), any());
        return meta.getAllValues().stream().filter(m -> m.contains(FlashLedger.POWER_OFF)).toList();
    }

    /** 원장에 남은 전원 차단 줄의 세부 단계 자리들. */
    private List<ProvisioningPhaseStep> powerOffSteps() {
        ArgumentCaptor<ProvisioningPhaseStep> step = ArgumentCaptor.forClass(ProvisioningPhaseStep.class);
        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder, org.mockito.Mockito.atLeastOnce())
                .recordInstant(any(), step.capture(), eq(ProvisioningStatus.SUCCEEDED), meta.capture(), any());
        List<ProvisioningPhaseStep> steps = new java.util.ArrayList<>();
        for (int i = 0; i < meta.getAllValues().size(); i++) {
            if (meta.getAllValues().get(i).contains(FlashLedger.POWER_OFF)) {
                steps.add(step.getAllValues().get(i));
            }
        }
        return steps;
    }

    private FlashContext context(ProvisioningProgress progress, List<ProvisioningHistory> history,
                                 FirmwareResolution resolution) {
        return new FlashContext(server(), progress, detail(), history, resolution, provider, T);
    }

    private static GuestServer server() {
        return GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    }

    private static GuestServerDetail detail() {
        return GuestServerDetail.builder()
                .bmcIp(IpAddressVO.of("10.10.0.51"))
                .bmcMac(MacAddressVO.of("00:1f:c6:e2:1b:01"))
                .boardSerial(SERIAL)
                .build();
    }

    private static ProvisioningProgress started() {
        ProvisioningProgress p = ProvisioningProgress.builder()
                .id(UUID.randomUUID())
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING)
                .lastTransitionAt(T)
                .build();
        p.start(T);
        return p;
    }

    private static ProvisioningProgress flashing(FirmwareAxis axis) {
        ProvisioningProgress p = started();
        p.positionAt(axis.getStep(), T);
        return p;
    }

    private static FirmwareResolution ready() {
        return new FirmwareResolution(
                AxisResolution.selected(1L, "F29", "/opt/fw/bios/image.RBU"),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc/image.ima_enc"));
    }

    /** BIOS 설정이 뒤따르는 할당에서 BIOS 를 구울 수 없다. BMC 는 구울 수 있다. */
    private static FirmwareResolution biosSettingBlocked(String sentence) {
        return new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED, sentence),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc/image.ima_enc"));
    }

    private static ProvisioningHistory openFlashRow(FirmwareAxis axis) {
        return ProvisioningHistory.openRunning(server(), axis.getStep(), T,
                ProvisioningHistory.flashTargetMeta("F29", 1L, "/redfish/v1/TaskService/Tasks/2"));
    }

    private static List<ProvisioningHistory> closedBoth() {
        return List.of(closed(FirmwareAxis.BIOS, "F29"), closed(FirmwareAxis.BMC, "13.06.27"));
    }

    private static List<ProvisioningHistory> closedWithTargets() {
        return closedBoth();
    }

    private static ProvisioningHistory closed(FirmwareAxis axis, String target) {
        return ProvisioningHistory.instant(server(), axis.getStep(), ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashTargetMeta(target, 1L, "/redfish/v1/TaskService/Tasks/2"),
                T.plusMinutes(1));
    }

    // ---- 전원 투입 · 재시도 기점 -------------------------------------------------

    @Test
    @DisplayName("HF24 · 전원 — 꺼져 있으면 무장 없이 켜기만 낸다(재시작 · 재시도 전원 경로는 쓰지 않는다)")
    void powerOn_offPowersOnWithoutArming() {
        given(powerService.powerState(any())).willReturn(PowerControlResult.sent(RedfishPowerState.OFF, "Off"));
        given(powerService.powerOnAndVerify(any())).willReturn(PowerControlResult.verified("켜짐"));

        new PowerOnStep(guard, powerService, timeoutPolicy, ledger)
                .execute(context(flashing(FirmwareAxis.BMC), closedBoth(), ready()));

        verify(powerService).powerOnAndVerify(any());
        verify(powerService, never()).powerOnOrRestart(any());
        verify(powerService, never()).reset(any(), any());
    }

    @Test
    @DisplayName("HF24 · 전원 — 켜진 채 옛 재무장 지연(4분)을 넘겨도 전원 명령 없이 복귀 시한까지 기다린다")
    void powerOn_onButNotReturnedWaitsWithoutPowerCommand() {
        given(powerService.powerState(any())).willReturn(PowerControlResult.sent(RedfishPowerState.ON, "ON"));
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        FlashContext late = new FlashContext(server(), progress, detail(), closedBoth(), ready(), provider,
                T.plusMinutes(6));   // 축 종료(T+1) 뒤 5분 — HF17 이었다면 재무장했을 시점

        new PowerOnStep(guard, powerService, timeoutPolicy, ledger).execute(late);

        verify(powerService, never()).powerOnAndVerify(any());
        verify(powerService, never()).powerOnOrRestart(any());
        verify(powerService, never()).reset(any(), any());
        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
        assertThat(progress.isFailed()).isFalse();
    }

    @Test
    @DisplayName("전원 — HF24 이전에 남은 재무장 사건 행은 복귀 기점이 되고 축 판정을 오염하지 않는다(과거 행 판독)")
    void powerOn_legacyRearmRowStillReadAsPhaseLevel() {
        given(powerService.powerState(any())).willReturn(PowerControlResult.sent(RedfishPowerState.ON, "ON"));
        ProvisioningHistory rearm = ProvisioningHistory.instant(server(), FirmwareAxis.BMC.getStep(),
                ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.PXE_REARM, "재시작"), T.plusMinutes(6));
        java.util.List<ProvisioningHistory> all = new java.util.ArrayList<>(closedBoth());
        all.add(rearm);
        FlashContext afterRearm = new FlashContext(server(), flashing(FirmwareAxis.BMC), detail(), all, ready(), provider,
                T.plusMinutes(12));

        assertThat(afterRearm.returnWaitSince()).isEqualTo(T.plusMinutes(6));   // 기점 = 재무장 사건
        assertThat(afterRearm.nextUntouchedAxis()).isEmpty();                   // 축 판정 오염 없음
    }

    @Test
    @DisplayName("전원 — 재시도 뒤에는 복귀 대기가 재시도 시각부터 다시 열린다(E2.5 D-7 returnWaitSince)")
    void powerOn_retryReopensReturnWindow() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        progress.markFailed(T.plusMinutes(25));
        progress.clearFailed(T.plusMinutes(25));   // 운영자 재시도 — lastTransitionAt 이 새 기점이 된다
        given(powerService.powerState(any())).willReturn(PowerControlResult.sent(RedfishPowerState.OFF, "Off"));
        given(powerService.powerOnAndVerify(any())).willReturn(PowerControlResult.verified("켜짐"));

        FlashContext late = new FlashContext(server(), progress, detail(), closedBoth(), ready(), provider,
                T.plusMinutes(30));   // 축 종료(T+1) 뒤 29분 — 종전 기점(축 종료)이면 즉시 만료였다

        new PowerOnStep(guard, powerService, timeoutPolicy, ledger).execute(late);

        assertThat(progress.isFailed()).isFalse();
        verify(powerService).powerOnAndVerify(any());
    }

    // ---- E2-4 — 전원 사건 기록 · 축 오염 방지 ----------------------------------

    @Test
    @DisplayName("착수 — 전원 차단 사건이 원장에 남는다(SUCCEEDED · power-off · 결과 메시지)")
    void begin_recordsPowerOffEvent() {
        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(context(started(), List.of(), ready()));

        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.BIOS_UPDATING),
                eq(ProvisioningStatus.SUCCEEDED), meta.capture(), any());
        assertThat(meta.getValue()).contains("\"origin\":\"power-off\"").contains("전원을 껐습니다.");
    }

    @Test
    @DisplayName("전원 — 투입이 검증되면 무장 결과를 detail 로 남기고, FAILED 면 사건 행이 없다")
    void powerOn_recordsEventOnlyWhenVerified() {
        given(powerService.powerState(any())).willReturn(PowerControlResult.sent(RedfishPowerState.OFF, "Off"));
        given(powerService.powerOnAndVerify(any())).willReturn(
                PowerControlResult.verified("다음 부팅 PXE 강제 : 반영 확인 · 전원이 켜졌습니다"));

        new PowerOnStep(guard, powerService, timeoutPolicy, ledger)
                .execute(context(flashing(FirmwareAxis.BMC), closedBoth(), ready()));

        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.BMC_UPDATING),
                eq(ProvisioningStatus.SUCCEEDED), meta.capture(), any());
        assertThat(meta.getValue()).contains("\"origin\":\"power-on\"").contains("반영 확인");

        // FAILED — 전원이 움직이지 않았으니 사건이 없다(D-4).
        org.mockito.Mockito.reset(recorder);
        given(powerService.powerOnAndVerify(any())).willReturn(
                PowerControlResult.failed(RedfishPowerState.OFF, "수동 개입 필요"));
        new PowerOnStep(guard, powerService, timeoutPolicy, ledger)
                .execute(context(flashing(FirmwareAxis.BMC), closedBoth(), ready()));
        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("오염 방지(F-A) — 전원 사건 행은 축 처리 판정에 끼지 않고, 복귀 기점은 그 행 시각이 된다")
    void powerRowsDoNotPolluteAxisJudgement() {
        ProvisioningHistory powerOffOnly = ProvisioningHistory.instant(server(), FirmwareAxis.BIOS.getStep(),
                ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.POWER_OFF, "차단"), T);
        FlashContext beforeFlash = new FlashContext(server(), flashing(FirmwareAxis.BIOS), detail(),
                List.of(powerOffOnly), ready(), provider, T);
        // 차단 행만 있는 BIOS 축은 여전히 "손 안 댄 축" 이다 — 아니면 굽기를 통째로 건너뛴다.
        assertThat(beforeFlash.nextUntouchedAxis()).contains(FirmwareAxis.BIOS);

        ProvisioningHistory powerOn = ProvisioningHistory.instant(server(), FirmwareAxis.BMC.getStep(),
                ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.POWER_ON, "투입"), T.plusMinutes(9));
        java.util.List<ProvisioningHistory> all = new java.util.ArrayList<>(closedBoth());
        all.add(powerOn);
        FlashContext afterPowerOn = new FlashContext(server(), flashing(FirmwareAxis.BMC), detail(),
                all, ready(), provider, T.plusMinutes(10));
        assertThat(afterPowerOn.nextUntouchedAxis()).isEmpty();                       // 실 종결 행이 판정
        assertThat(afterPowerOn.closedRowOf(FirmwareAxis.BMC))                        // 축 결과 = 목표 행
                .hasValueSatisfying(row -> assertThat(row.flashTargetVersion()).isNotNull());
        assertThat(afterPowerOn.returnWaitSince()).isEqualTo(T.plusMinutes(9));       // 기점 = 투입 사건
    }

    // ---- E2-4 CP5 F-2 — 신원 확인이 커서 이동보다 먼저다(livelock 재발 방지) --------

    @Test
    @DisplayName("축 착수 — 신원이 확인되지 않으면 커서도 전이 시각도 움직이지 않는다(시한이 되감기지 않는다)")
    void axis_identityFailureKeepsCursorAndClock() {
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.UNREACHABLE);
        given(rediscovery.currentAddressOf(any())).willReturn(Optional.empty());
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        FlashContext ctx = new FlashContext(server(), progress, detail(),
                List.of(closed(FirmwareAxis.BIOS, "F29")), ready(), provider, T.plusMinutes(3));

        new FlashAxisStep(guard, ledger, events).execute(ctx);

        assertThat(progress.getCurrentStep()).isEqualTo(FirmwareAxis.BIOS.getStep());   // BMC 로 전진 안 함
        assertThat(progress.getLastTransitionAt()).isEqualTo(T);                        // 시한 기점 불변
        assertThat(progress.isFailed()).isFalse();
    }

    @Test
    @DisplayName("축 착수 — 건너뜀 경로는 신원 없이도 커서를 전진시키고 SKIPPED 를 남긴다(종전 동작 유지)")
    void axis_skipPathStillAdvancesCursor() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        FlashContext ctx = new FlashContext(server(), progress, detail(),
                List.of(closed(FirmwareAxis.BIOS, "F29")), null, provider, T.plusMinutes(3));   // 해석 없음 → skip

        new FlashAxisStep(guard, ledger, events).execute(ctx);

        assertThat(progress.getCurrentStep()).isEqualTo(FirmwareAxis.BMC.getStep());
        verify(recorder).recordInstant(any(), eq(FirmwareAxis.BMC.getStep()),
                eq(ProvisioningStatus.SKIPPED), any(), any());
    }


    // ---- HF48-3 — 사건 줄 ---------------------------------------------------------

    @Test
    @DisplayName("HF48-3 반영 확인: 확인한 버전을 실은 줄을 이 단계의 자리에 남기고 다음 단계로 넘긴다")
    void verify_writesTheVerifiedEventBeforeAdvancing() {
        given(provider.readVersion(any(), eq(FirmwareAxis.BIOS))).willReturn(Optional.of("F29"));
        given(provider.readVersion(any(), eq(FirmwareAxis.BMC))).willReturn(Optional.of("13.06.27"));
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);

        new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware).execute(context(progress, closedWithTargets(), ready()));

        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(recorder, cursorAdvancer);
        order.verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.BMC_UPDATING), eq(ProvisioningStatus.SUCCEEDED),
                meta.capture(), any());
        order.verify(cursorAdvancer).advanceOrComplete(eq(progress), any(), any());
        assertThat(meta.getValue()).contains("\"origin\":\"verify-completed\"")
                .contains("읽은 버전이 목표 버전과 같습니다(BIOS F29, BMC 13.06.27).");
    }

    @Test
    @DisplayName("HF48-3 반영 확인: 구운 펌웨어가 없으면 대조할 것이 없었다고 적는다. 이 줄이 단계의 끝 시각이 된다")
    void verify_nothingFlashedStillWritesTheEvent() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        List<ProvisioningHistory> skippedBoth = List.of(skipped(FirmwareAxis.BIOS), skipped(FirmwareAxis.BMC));

        new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware).execute(context(progress, skippedBoth, ready()));

        assertThat(metaOf(ProvisioningStatus.SUCCEEDED)).contains("\"origin\":\"verify-completed\"")
                .contains("구운 펌웨어가 없어 확인할 것이 없습니다.");
        verify(cursorAdvancer).advanceOrComplete(eq(progress), any(), any());
    }

    @Test
    @DisplayName("HF48-3 반영이 어긋나면 반영 확인 줄을 쓰지 않는다")
    void verify_mismatchWritesNoVerifiedEvent() {
        given(provider.readVersion(any(), eq(FirmwareAxis.BIOS))).willReturn(Optional.of("F28"));
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);

        new VerifyFlashStep(guard, cursorAdvancer, ledger, installedFirmware).execute(context(progress, closedWithTargets(), ready()));

        verify(recorder, never()).recordInstant(any(), any(), eq(ProvisioningStatus.SUCCEEDED), any(), any());
    }

    @Test
    @DisplayName("HF48-3 건너뛴 펌웨어의 줄에는 원인만 적는다. 어느 펌웨어를 건너뛰었는지는 표의 앞 칸이 말한다")
    void axis_skipWritesTheCauseOnly() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        FirmwareResolution biosNotApproved = new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.NOT_APPROVED),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc/image.ima_enc"));

        new FlashAxisStep(guard, ledger, events).execute(context(progress, List.of(), biosNotApproved));

        assertThat(metaOf(ProvisioningStatus.SKIPPED)).contains("\"detail\":\"정의서가 지정한 펌웨어가 승인되지 않았습니다.\"");
    }

    @Test
    @DisplayName("HF48-3 구울 펌웨어가 정해지지 않은 줄에도 마침표가 붙는다")
    void axis_undecidedSkipIsASentence() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);
        FlashContext ctx = new FlashContext(server(), progress, detail(), List.of(closed(FirmwareAxis.BIOS, "F29")), null,
                provider, T.plusMinutes(3));

        new FlashAxisStep(guard, ledger, events).execute(ctx);

        assertThat(metaOf(ProvisioningStatus.SKIPPED)).contains("\"detail\":\"구울 펌웨어가 정해지지 않았습니다.\"");
    }

    @Test
    @DisplayName("HF48-3 구울 수 없어 실패로 닫는 줄: 판정이 지은 문장은 스스로 펌웨어를 말하므로 이름을 덧붙이지 않고 마침표만 붙인다")
    void axis_blockedFailureUsesTheResolversSentenceAsIs() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BIOS);

        new FlashAxisStep(guard, ledger, events).execute(
                context(progress, List.of(), biosSettingBlocked("할당된 BIOS 세팅 템플릿이 삭제되어 호환을 확인할 수 없습니다")));

        assertThat(metaOf(ProvisioningStatus.FAILED)).contains(FlashLedger.RESOLVE_BLOCKED)
                .contains("\"detail\":\"할당된 BIOS 세팅 템플릿이 삭제되어 호환을 확인할 수 없습니다.\"");
    }

    @Test
    @DisplayName("HF48-3 게이트는 대기로 들일 때와 풀 때 그 단계의 실행기에 알린다. 이미 대기 중인 주기에는 알리지 않는다")
    void gate_tellsTheExecutorOnEnterAndRelease() {
        var executor = org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.phase.ProvisioningPhaseExecutor.class);
        given(executor.phase()).willReturn(com.example.serverprovision.execution.enums.ProvisioningPhase.FIRMWARE_UPDATING);
        given(executor.readiness(any(), any())).willReturn(shortage());
        var gate = new com.example.serverprovision.execution.engine.boot.PhaseEntryGate(
                new com.example.serverprovision.execution.engine.phase.PhaseExecutorRegistry(List.of(executor)),
                org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.phase.PhaseHalter.class), recorder,
                new com.example.serverprovision.execution.engine.phase.HoldTtlPolicy(java.time.Duration.ofHours(48)));
        ProvisioningProgress progress = started();
        com.example.serverprovision.execution.entity.GuestServer server = server();

        gate.evaluate(server, progress, T);
        gate.evaluate(server, progress, T.plusSeconds(10));   // 이미 대기 중

        verify(executor).onHoldEntered(server, progress, T);
        verify(executor, never()).onHoldReleased(any(), any(), any());

        given(executor.readiness(any(), any())).willReturn(com.example.serverprovision.execution.engine.phase.PhaseReadiness.ready());
        gate.evaluate(server, progress, T.plusSeconds(20));
        gate.evaluate(server, progress, T.plusSeconds(30));   // 풀린 뒤

        verify(executor).onHoldReleased(server, progress, T.plusSeconds(20));
        verify(executor).onHoldEntered(any(), any(), any());
    }

    @Test
    @DisplayName("HF48-3 사건 줄은 어느 펌웨어의 결과도 아니다. 단계 진입과 대기, 재시도, 단절을 거친 서버도 손대지 않은 펌웨어부터 굽는다")
    void eventRowsDoNotMarkAnAxisAsHandled() {
        List<ProvisioningHistory> events = java.util.stream.Stream.of(FlashLedger.PHASE_ENTERED, FlashLedger.HOLD_ENTERED, FlashLedger.HOLD_RELEASED,
                        FlashLedger.RETRIED, FlashLedger.BMC_LOST, FlashLedger.BMC_RECOVERED, FlashLedger.VERIFIED)
                .map(origin -> ProvisioningHistory.instant(server(), FirmwareAxis.BIOS.getStep(), ProvisioningStatus.SUCCEEDED,
                        ProvisioningHistory.flashOutcomeMeta(origin, "사건"), T.plusMinutes(1)))
                .toList();
        FlashContext ctx = context(started(), events, ready());

        assertThat(ctx.nextUntouchedAxis()).contains(FirmwareAxis.BIOS);
        assertThat(ctx.nextAxisToFlash()).contains(FirmwareAxis.BIOS);
        assertThat(ctx.openRowOf(FirmwareAxis.BIOS)).isEmpty();
        assertThat(ctx.returnWaitSince()).isEqualTo(T);   // 복귀 대기의 기점도 사건 줄에 밀리지 않는다
    }

    private static ProvisioningHistory skipped(FirmwareAxis axis) {
        return ProvisioningHistory.instant(server(), axis.getStep(), ProvisioningStatus.SKIPPED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.RESOLVE_SKIPPED, "정의서가 지정한 펌웨어가 승인되지 않았습니다."), T.plusMinutes(1));
    }


    // ---- HF48-3 — 굽는 중의 접촉 사건 ------------------------------------------------

    private PollFlashTaskStep pollStep() {
        return new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, observations, progressBoard, confirmation,
                new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger));
    }

    private static ProvisioningHistory lostRow() {
        return ProvisioningHistory.instant(server(), FirmwareAxis.BMC.getStep(), ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.BMC_LOST, "BMC 에 닿지 못해 다시 시도합니다."), T.plusMinutes(1));
    }

    @Test
    @DisplayName("HF48-3 굽는 중에 처음 닿지 못하면 단절 한 줄을 남긴다. 굽기가 끝나지 않아 재기동 문장이 아니다. 굽기 기록은 열린 채다")
    void poll_firstMissWhileFlashingWritesLost() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        ProvisioningHistory row = ProvisioningHistory.openRunning(server(), FirmwareAxis.BMC.getStep(), T,
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/redfish/v1/TaskService/Tasks/2"));
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.UNREACHABLE);

        pollStep().execute(new FlashContext(server(), progress, detail(), List.of(row), ready(), provider, T.plusMinutes(2)));

        assertThat(metaOf(ProvisioningStatus.SUCCEEDED)).contains("\"origin\":\"bmc-lost\"")
                .contains("BMC 에 닿지 못해 다시 시도합니다.").doesNotContain("재기동");
        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
    }

    @Test
    @DisplayName("HF48-3 굽기 시한이 지난 주기에 닿지 못하면 단절 줄 없이 굽기 기록만 실패로 닫는다")
    void poll_missAtTheLimitWritesNoLost() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        ProvisioningHistory row = openFlashRow(FirmwareAxis.BMC);
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.UNREACHABLE);

        pollStep().execute(new FlashContext(server(), progress, detail(), List.of(row), ready(), provider, T.plusMinutes(31)));

        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(progress.isFailed()).isTrue();
    }

    @Test
    @DisplayName("HF48-3 끊겼던 BMC 가 굽기 시한이 지난 주기에 답하면 복구 한 줄을 남기고 굽기 기록을 실패로 닫는다")
    void poll_reachAtTheLimitAfterLossWritesRecovered() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        ProvisioningHistory row = openFlashRow(FirmwareAxis.BMC);
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.RUNNING);

        pollStep().execute(new FlashContext(server(), progress, detail(), List.of(row, lostRow()), ready(), provider, T.plusMinutes(31)));

        assertThat(metaOf(ProvisioningStatus.SUCCEEDED)).contains("\"origin\":\"bmc-recovered\"");
        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
    }

    @Test
    @DisplayName("HF48-3 끊겼던 BMC 가 굽는 중에 다시 답하면 복구 한 줄을 남긴다")
    void poll_reachAfterLossWritesRecovered() {
        ProvisioningProgress progress = flashing(FirmwareAxis.BMC);
        ProvisioningHistory row = openFlashRow(FirmwareAxis.BMC);
        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.RUNNING);

        pollStep().execute(new FlashContext(server(), progress, detail(), List.of(row, lostRow()), ready(), provider, T.plusMinutes(3)));

        assertThat(metaOf(ProvisioningStatus.SUCCEEDED)).contains("\"origin\":\"bmc-recovered\"").contains("BMC 에 다시 닿았습니다.");
        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
    }
}
