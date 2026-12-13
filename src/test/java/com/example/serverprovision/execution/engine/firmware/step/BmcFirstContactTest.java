package com.example.serverprovision.execution.engine.firmware.step;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.WorkerObservations;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.BmcContact;
import com.example.serverprovision.execution.engine.firmware.BmcContactBoard;
import com.example.serverprovision.execution.engine.firmware.BmcContactStatus;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.BmcIdentityGuard;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.firmware.FlashProgressBoard;
import com.example.serverprovision.execution.engine.firmware.FlashRequestConfirmation;
import com.example.serverprovision.execution.engine.firmware.FlashTaskLookup;
import com.example.serverprovision.execution.engine.firmware.FlashTaskState;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import com.example.serverprovision.execution.engine.firmware.IdentityCheck;
import com.example.serverprovision.execution.engine.firmware.IdentityFailure;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.BmcAddressRediscovery;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.execution.vo.MacAddressVO;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.global.redfish.RedfishResetType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 착수 전 BMC 첫 접촉의 한도, 접촉 기록, 닿지 못한 사유, 전원 차단 전의 진행 기록 확정을 본다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BmcFirstContactTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 13, 14, 0);
    private static final String SERIAL = "BOARD-SERIAL-1";

    @Mock ProvisioningHistoryRecorder recorder;
    @Mock FirmwareUpdateProvider provider;
    @Mock RedfishPowerService powerService;
    @Mock BmcAddressRediscovery rediscovery;
    @Mock ProvisioningProgressRepository progressRepository;
    @Mock FirmwareImageTokenRegistry tokenRegistry;

    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    private final BmcContactBoard contactBoard = new BmcContactBoard(new MockEnvironment());
    private FlashLedger ledger;
    private FlashTimeoutPolicy timeoutPolicy;
    private BmcIdentityGuard guard;

    @BeforeEach
    void setUp() {
        ledger = new FlashLedger(recorder);
        timeoutPolicy = new FlashTimeoutPolicy(new MockEnvironment());
        guard = new BmcIdentityGuard(new BmcIdentityProbe(rediscovery), timeoutPolicy, ledger, new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger));
        given(provider.checkIdentity(any(), any())).willCallRealMethod();
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.UNREACHABLE);
        given(rediscovery.currentAddressOf(any())).willReturn(Optional.empty());
        given(powerService.reset(any(), any())).willReturn(PowerControlResult.sent(RedfishPowerState.OFF, "차단"));
    }

    private ProvisioningProgress beforeStart() {
        ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID())
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(T).build();
        progress.start(T);
        return progress;
    }

    private FlashContext at(ProvisioningProgress progress, LocalDateTime now) {
        GuestServerDetail detail = GuestServerDetail.builder().bmcIp(IpAddressVO.of("10.10.0.51"))
                .bmcMac(MacAddressVO.of("00:1f:c6:e2:1b:01")).boardSerial(SERIAL).build();
        FirmwareResolution ready = new FirmwareResolution(
                AxisResolution.selected(1L, "F29", "/opt/fw/bios/image.RBU"),
                AxisResolution.selected(2L, "13.06.27", "/opt/fw/bmc/image.ima_enc"));
        return new FlashContext(server, progress, detail, List.of(), ready, provider, now);
    }

    private String failureMeta() {
        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder).recordInstant(any(), any(), eq(ProvisioningStatus.FAILED), meta.capture(), any());
        return meta.getValue();
    }

    @Test
    @DisplayName("착수 전 신원 확인은 굽기 시한(15분)이 아니라 첫 접촉 한도(5분)에 실패로 닫힌다. 그 전에는 실패를 적지 않는다")
    void firstContactExpiresAtFiveMinutes() {
        ProvisioningProgress progress = beforeStart();

        assertThat(guard.confirm(at(progress, T.plusMinutes(4).plusSeconds(59)), FirmwareAxis.BIOS)).isFalse();
        assertThat(progress.isFailed()).isFalse();
        verify(recorder, never()).recordInstant(any(), any(), org.mockito.ArgumentMatchers.eq(ProvisioningStatus.FAILED), any(), any());

        assertThat(guard.confirm(at(progress, T.plusMinutes(5).plusSeconds(1)), FirmwareAxis.BIOS)).isFalse();
        assertThat(progress.isFailed()).isTrue();
        assertThat(failureMeta()).contains(FlashLedger.BMC_UNREACHABLE);
    }

    @Test
    @DisplayName("착수한 뒤의 신원 확인은 그 펌웨어의 굽기 시한을 그대로 쓴다. BMC 를 구운 뒤의 재기동을 5분으로 끊지 않는다")
    void afterStartKeepsTheAxisLimit() {
        ProvisioningProgress progress = beforeStart();
        progress.positionAt(ProvisioningPhaseStep.BMC_UPDATING, T);

        assertThat(guard.confirm(at(progress, T.plusMinutes(29)), FirmwareAxis.BMC)).isFalse();
        assertThat(progress.isFailed()).isFalse();

        assertThat(guard.confirm(at(progress, T.plusMinutes(31)), FirmwareAxis.BMC)).isFalse();
        assertThat(progress.isFailed()).isTrue();
    }

    @Test
    @DisplayName("첫 접촉 한도는 설정이 이긴다")
    void firstContactLimitComesFromConfiguration() {
        FlashTimeoutPolicy tuned = new FlashTimeoutPolicy(new MockEnvironment()
                .withProperty("provision.execution.flash-timeout.first-contact", "2m"));

        assertThat(tuned.identityLimit(true, FirmwareAxis.BMC)).hasMinutes(2);
        assertThat(tuned.identityLimit(false, FirmwareAxis.BMC)).hasMinutes(30);
        assertThat(timeoutPolicy.identityLimit(true, FirmwareAxis.BIOS)).hasMinutes(5);
    }

    @Test
    @DisplayName("닿지 못한 사유: 새 주소를 찾아볼 수단이 없었으면 찾지 못했다고 말하지 않는다")
    void unreachableDetailDoesNotClaimASearchThatDidNotHappen() {
        given(rediscovery.canSearch(any())).willReturn(false);

        guard.confirm(at(beforeStart(), T.plusMinutes(6)), FirmwareAxis.BIOS);

        assertThat(failureMeta()).contains("BMC 에 닿지 못했습니다.").doesNotContain("새 주소");
    }

    @Test
    @DisplayName("닿지 못한 사유: 임대 기록에서 찾아봤지만 없었으면 그 사실을 함께 말한다")
    void unreachableDetailSaysSearchedWhenLeasesExist() {
        given(rediscovery.canSearch(any())).willReturn(true);

        guard.confirm(at(beforeStart(), T.plusMinutes(6)), FirmwareAxis.BIOS);

        assertThat(failureMeta()).contains("BMC 에 닿지 못했고 새 주소도 찾지 못했습니다.");
    }

    @Test
    @DisplayName("보드 시리얼이 없으면 접촉 실패로 세지 않고, 시한이 지나면 시리얼을 사유로 닫는다")
    void missingSerialIsNotAContactFailure() {
        willReturn(IdentityCheck.unreachable(IdentityFailure.NO_EXPECTED_SERIAL)).given(provider).checkIdentity(any(), any());
        ProvisioningProgress progress = beforeStart();

        guard.confirm(at(progress, T.plusSeconds(10)), FirmwareAxis.BIOS);
        assertThat(contactBoard.of(server.getId())).isEmpty();

        guard.confirm(at(progress, T.plusMinutes(6)), FirmwareAxis.BIOS);
        assertThat(failureMeta()).contains("보드 시리얼이 없어 BMC 신원을 확인하지 못했습니다. 진단을 다시 수집해야 합니다.");
    }

    @Test
    @DisplayName("BMC 가 답했지만 신원을 읽지 못한 것은 닿은 것이다. 연결 경고의 재료가 되지 않는다")
    void answerWithoutIdentityCountsAsReached() {
        willReturn(IdentityCheck.unreachable(IdentityFailure.RESPONDED_WITHOUT_IDENTITY))
                .given(provider).checkIdentity(any(), any());
        ProvisioningProgress progress = beforeStart();

        for (int i = 1; i <= 4; i++) {
            guard.confirm(at(progress, T.plusSeconds(13L * i)), FirmwareAxis.BIOS);
        }
        BmcContact contact = contactBoard.of(server.getId()).orElseThrow();
        assertThat(contact.consecutiveFailures()).isZero();
        assertThat(contact.lastReachedAt()).isEqualTo(T.plusSeconds(52));

        guard.confirm(at(progress, T.plusMinutes(6)), FirmwareAxis.BIOS);
        assertThat(failureMeta()).contains("BMC 가 응답했지만 신원을 확인하지 못했습니다.");
    }

    @Test
    @DisplayName("연결하지 못한 확인이 세 번 이어지면 경고가 되고, 닿으면 풀린다")
    void threeFailedConfirmsWarnAndAMatchClears() {
        ProvisioningProgress progress = beforeStart();
        for (int i = 1; i <= 3; i++) {
            guard.confirm(at(progress, T.plusSeconds(13L * i)), FirmwareAxis.BIOS);
        }
        BmcContact lost = contactBoard.of(server.getId()).orElseThrow();
        assertThat(contactBoard.statusOf(lost, T, false, T.plusSeconds(40))).isEqualTo(BmcContactStatus.WARNING);
        assertThat(lost.unreachableSince()).isEqualTo(T.plusSeconds(13));

        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.MATCHED);
        assertThat(guard.confirm(at(progress, T.plusSeconds(52)), FirmwareAxis.BIOS)).isTrue();
        assertThat(contactBoard.statusOf(contactBoard.of(server.getId()).orElseThrow(), T, false, T.plusSeconds(53)))
                .isEqualTo(BmcContactStatus.REACHED);
    }

    @Test
    @DisplayName("착수: 커서를 고정한 진행 기록을 확정한 다음에 전원을 끊는다")
    void beginFlushesProgressBeforePowerOff() {
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.MATCHED);

        new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(at(beforeStart(), T.plusSeconds(10)));

        InOrder order = inOrder(progressRepository, powerService);
        order.verify(progressRepository).flush();
        order.verify(powerService).reset(any(), eq(RedfishResetType.FORCE_OFF));
    }

    @Test
    @DisplayName("착수: 운영자가 먼저 그만둬 진행 기록의 확정이 충돌하면 전원 차단이 나가지 않는다")
    void beginSendsNoPowerOffWhenTheOperatorStoppedFirst() {
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.MATCHED);
        willThrow(new ObjectOptimisticLockingFailureException(ProvisioningProgress.class, "progress"))
                .given(progressRepository).flush();

        assertThatThrownBy(() -> new BeginFlashStep(guard, progressRepository, powerService, ledger)
                .execute(at(beforeStart(), T.plusSeconds(10))))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        verify(powerService, never()).reset(any(), any());
    }

    @Test
    @DisplayName("굽는 중 Task 를 읽지 못하면 닿지 못한 것으로, 읽으면 닿은 것으로 적는다")
    void pollRecordsContactWhileFlashing() {
        ProvisioningProgress progress = beforeStart();
        progress.positionAt(ProvisioningPhaseStep.BIOS_UPDATING, T);
        ProvisioningHistory open = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("F29", 1L, "/redfish/v1/TaskService/Tasks/2"));
        PollFlashTaskStep poll = new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, new WorkerObservations(),
                new FlashProgressBoard(), new FlashRequestConfirmation(timeoutPolicy, tokenRegistry), new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger));
        FlashContext base = at(progress, T.plusSeconds(20));
        FlashContext context = new FlashContext(server, progress, base.detail(), List.of(open), base.resolution(), provider,
                T.plusSeconds(20));

        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.UNREACHABLE);
        poll.execute(context);
        assertThat(contactBoard.of(server.getId()).orElseThrow().consecutiveFailures()).isEqualTo(1);

        given(provider.pollTask(any(), any())).willReturn(FlashTaskState.RUNNING);
        given(provider.pollProgress(any())).willReturn(Optional.empty());
        poll.execute(context);
        assertThat(contactBoard.of(server.getId()).orElseThrow().consecutiveFailures()).isZero();
    }

    @Test
    @DisplayName("굽기 요청의 결과를 모르는 기록에서 Task 목록을 연결하지 못해 못 읽으면 닿지 못한 것으로 적는다")
    void unsettledLookupRecordsNotConnected() {
        ProvisioningProgress progress = beforeStart();
        progress.positionAt(ProvisioningPhaseStep.BIOS_UPDATING, T);
        ProvisioningHistory open = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("F29", 1L, null));
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.notConnected());
        PollFlashTaskStep poll = new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, new WorkerObservations(),
                new FlashProgressBoard(), new FlashRequestConfirmation(timeoutPolicy, tokenRegistry), new com.example.serverprovision.execution.engine.firmware.BmcContactJournal(contactBoard, ledger));
        FlashContext base = at(progress, T.plusSeconds(20));

        poll.execute(new FlashContext(server, progress, base.detail(), List.of(open), base.resolution(), provider,
                T.plusSeconds(20)));

        assertThat(contactBoard.of(server.getId()).orElseThrow().consecutiveFailures()).isEqualTo(1);
    }


    // ---- HF48-3 — 접촉 사건과 실패가 닫은 대기 ---------------------------------------

    @Test
    @DisplayName("HF48-3 한도 안에서 처음 닿지 못하면 실패가 아니라 단절 한 줄을 남긴다")
    void firstMissWithinTheLimitWritesLost() {
        ProvisioningProgress progress = beforeStart();

        assertThat(guard.confirm(at(progress, T.plusSeconds(10)), FirmwareAxis.BIOS)).isFalse();

        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.BIOS_UPDATING), eq(ProvisioningStatus.SUCCEEDED),
                meta.capture(), any());
        assertThat(meta.getValue()).contains("\"origin\":\"bmc-lost\"").contains("BMC 에 닿지 못해 다시 시도합니다.");
        assertThat(progress.isFailed()).isFalse();
    }

    @Test
    @DisplayName("HF48-3 닿지 못한 그 주기에 한도가 지나 있으면 단절 줄 없이 실패만 적는다. 실패 줄에는 닫힌 대기(첫 신원 확인)가 실린다")
    void missAtTheLimitWritesOnlyTheFailure() {
        ProvisioningProgress progress = beforeStart();

        assertThat(guard.confirm(at(progress, T.plusMinutes(5).plusSeconds(1)), FirmwareAxis.BIOS)).isFalse();

        verify(recorder, never()).recordInstant(any(), any(), eq(ProvisioningStatus.SUCCEEDED), any(), any());
        assertThat(failureMeta()).contains(FlashLedger.BMC_UNREACHABLE).contains("\"wait\":\"BMC_FIRST_CONTACT\"");
    }

    @Test
    @DisplayName("HF48-3 착수한 뒤의 신원 확인 실패에는 닫힌 대기가 재확인으로 실린다. 다른 장비가 답한 실패도 같다")
    void failuresAfterStartCloseTheRecontactWait() {
        ProvisioningProgress unreachable = beforeStart();
        unreachable.positionAt(ProvisioningPhaseStep.BMC_UPDATING, T);
        assertThat(guard.confirm(at(unreachable, T.plusMinutes(31)), FirmwareAxis.BMC)).isFalse();
        assertThat(failureMeta()).contains(FlashLedger.BMC_UNREACHABLE).contains("\"wait\":\"BMC_RECONTACT\"");

        org.mockito.Mockito.clearInvocations(recorder);
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.MISMATCHED);
        ProvisioningProgress mismatched = beforeStart();
        mismatched.positionAt(ProvisioningPhaseStep.BMC_UPDATING, T);
        assertThat(guard.confirm(at(mismatched, T.plusSeconds(10)), FirmwareAxis.BMC)).isFalse();
        assertThat(failureMeta()).contains(FlashLedger.IDENTITY_MISMATCH).contains("\"wait\":\"BMC_RECONTACT\"");
    }


    @Test
    @DisplayName("HF48-3 끊긴 채에서 다른 장비가 답하면 복구 줄을 쓰지 않는다. 우리 BMC 에 닿은 것이 아니다. 신원 불일치 실패만 남는다")
    void mismatchAfterLossWritesOnlyTheFailure() {
        given(provider.verifyIdentity(any(), any())).willReturn(BmcIdentity.MISMATCHED);
        ProvisioningProgress progress = beforeStart();
        ProvisioningHistory lost = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.BMC_LOST, "끊김"), T.plusSeconds(10));
        GuestServerDetail detail = GuestServerDetail.builder().bmcIp(IpAddressVO.of("10.10.0.51"))
                .bmcMac(MacAddressVO.of("00:1f:c6:e2:1b:01")).boardSerial(SERIAL).build();
        FlashContext ctx = new FlashContext(server, progress, detail, List.of(lost), null, provider, T.plusSeconds(20));

        assertThat(guard.confirm(ctx, FirmwareAxis.BIOS)).isFalse();

        verify(recorder, never()).recordInstant(any(), any(), eq(ProvisioningStatus.SUCCEEDED), any(), any());
        assertThat(failureMeta()).contains(FlashLedger.IDENTITY_MISMATCH).contains("\"wait\":\"BMC_FIRST_CONTACT\"");
    }
}
