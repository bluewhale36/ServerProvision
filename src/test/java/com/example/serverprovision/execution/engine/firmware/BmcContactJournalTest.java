package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.firmware.step.FlashContext;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** HF48-3 — BMC 연결이 끊긴 때와 돌아온 때에만 원장에 한 줄씩 남긴다. 판정의 재료는 기록판이 아니라 원장이다. */
@ExtendWith(MockitoExtension.class)
class BmcContactJournalTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 13, 17, 0);

    @Mock ProvisioningHistoryRecorder recorder;

    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    private final BmcContactBoard board = new BmcContactBoard(new MockEnvironment());
    private ProvisioningProgress progress;
    private BmcContactJournal journal;

    @BeforeEach
    void setUp() {
        journal = new BmcContactJournal(board, new FlashLedger(recorder));
        progress = ProvisioningProgress.builder().id(UUID.randomUUID())
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(T).build();
        progress.start(T);
    }

    @Test
    @DisplayName("닿던 BMC 에 처음 닿지 못하면 단절 한 줄을 커서 자리에 남긴다")
    void firstMissWritesLost() {
        journal.record(context(List.of()), BmcContactEffect.UNREACHED);

        assertThat(writtenMeta()).contains("\"origin\":\"bmc-lost\"").contains(BmcContactJournal.LOST_DETAIL);
        assertThat(board.of(server.getId()).orElseThrow().consecutiveFailures()).isEqualTo(1);
    }

    @Test
    @DisplayName("끊긴 채 계속 닿지 못하면 줄을 더 적지 않는다. 기록판의 횟수만 오른다")
    void staysSilentWhileLost() {
        journal.record(context(List.of(contactRow(FlashLedger.BMC_LOST))), BmcContactEffect.UNREACHED);

        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
        assertThat(board.of(server.getId()).orElseThrow().consecutiveFailures()).isEqualTo(1);
    }

    @Test
    @DisplayName("끊겼던 BMC 에 다시 닿으면 복구 한 줄을 남긴다")
    void reachAfterLostWritesRecovered() {
        journal.record(context(List.of(contactRow(FlashLedger.BMC_LOST))), BmcContactEffect.REACHED);

        assertThat(writtenMeta()).contains("\"origin\":\"bmc-recovered\"").contains(BmcContactJournal.RECOVERED_DETAIL);
    }

    @Test
    @DisplayName("끊긴 적이 없거나 이미 복구한 BMC 에 닿으면 적지 않는다")
    void reachWithoutLossWritesNothing() {
        journal.record(context(List.of()), BmcContactEffect.REACHED);
        journal.record(context(List.of(contactRow(FlashLedger.BMC_LOST), contactRow(FlashLedger.BMC_RECOVERED))),
                BmcContactEffect.REACHED);

        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("복구한 뒤 다시 끊기면 단절 줄을 새로 남긴다")
    void lostAgainAfterRecovery() {
        journal.record(context(List.of(contactRow(FlashLedger.BMC_LOST), contactRow(FlashLedger.BMC_RECOVERED))),
                BmcContactEffect.UNREACHED);

        assertThat(writtenMeta()).contains("\"origin\":\"bmc-lost\"");
    }

    @Test
    @DisplayName("재시도하면 새 시도다. 앞 시도에서 끊긴 채 실패했어도 여전히 닿지 않으면 단절 줄을 새로 남기고, 닿으면 적지 않는다")
    void retryStartsANewAttempt() {
        List<ProvisioningHistory> afterRetry = List.of(contactRow(FlashLedger.BMC_LOST), contactRow(FlashLedger.RETRIED));

        journal.record(context(afterRetry), BmcContactEffect.REACHED);
        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());

        journal.record(context(afterRetry), BmcContactEffect.UNREACHED);
        assertThat(writtenMeta()).contains("\"origin\":\"bmc-lost\"");
    }

    @Test
    @DisplayName("BMC 를 구운 직후의 단절은 재기동이라 예정된 일이다. 그 줄의 문장이 그렇게 말한다")
    void lostDuringTheBmcRebootSaysSo() {
        ProvisioningHistory bmcFlash = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING, T.minusMinutes(3),
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/redfish/v1/TaskService/Tasks/2"));
        bmcFlash.closeFlash(ProvisioningStatus.SUCCEEDED, FlashLedger.FLASH_COMPLETED, "전송 완료", T.minusMinutes(1));

        journal.record(context(List.of(bmcFlash)), BmcContactEffect.UNREACHED);

        assertThat(writtenMeta()).contains("\"origin\":\"bmc-lost\"").contains(BmcContactJournal.REBOOTING_DETAIL);
    }

    @Test
    @DisplayName("BMC 가 굽기 요청을 받아들였는지 모르는 굽기 기록(작업 경로 없음) 중의 단절은 재기동이라고 적지 않는다. 닿지 않은 요청을 두고 '구운 뒤' 라고 하지 않는다")
    void lostBeforeTheFlashRequestSettledIsPlain() {
        ProvisioningHistory unsettled = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING, T.minusSeconds(20),
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, null));

        journal.record(context(List.of(unsettled)), BmcContactEffect.UNREACHED);

        assertThat(writtenMeta()).contains("\"origin\":\"bmc-lost\"").contains(BmcContactJournal.LOST_DETAIL)
                .doesNotContain("재기동");
    }

    @Test
    @DisplayName("BMC 가 굽는 중(작업 경로 있음, 굽기 완료 판정 전)의 단절은 재기동이라고 적지 않는다. 굽기가 끝나지 않았는데 '구운 뒤' 라고 하지 않는다")
    void lostWhileTheBmcIsFlashingIsPlain() {
        ProvisioningHistory flashing = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING, T.minusMinutes(2),
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/redfish/v1/TaskService/Tasks/2"));

        journal.record(context(List.of(flashing)), BmcContactEffect.UNREACHED);

        assertThat(writtenMeta()).contains("\"origin\":\"bmc-lost\"").contains(BmcContactJournal.LOST_DETAIL)
                .doesNotContain("재기동");
    }

    @Test
    @DisplayName("BMC 를 부르지 않은 주기는 아무것도 적지 않는다")
    void noAttemptWritesNothing() {
        journal.record(context(List.of(contactRow(FlashLedger.BMC_LOST))), BmcContactEffect.NONE);

        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("이 접촉을 끝으로 대기를 실패로 닫는 주기는 기록판에만 적는다. '다시 시도합니다' 뒤에 실패가 붙지 않는다")
    void closingCycleWritesOnlyToTheBoard() {
        journal.recordClosing(context(List.of()), BmcContactEffect.UNREACHED);

        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
        assertThat(board.of(server.getId()).orElseThrow().consecutiveFailures()).isEqualTo(1);
    }

    @Test
    @DisplayName("대기를 실패로 닫는 주기여도, 끊겼던 BMC 에 닿았으면 복구 한 줄을 남긴다. 닿은 것은 사실이다")
    void closingCycleStillWritesRecovered() {
        journal.recordClosing(context(List.of(contactRow(FlashLedger.BMC_LOST))), BmcContactEffect.REACHED);

        assertThat(writtenMeta()).contains("\"origin\":\"bmc-recovered\"").contains(BmcContactJournal.RECOVERED_DETAIL);
    }

    @Test
    @DisplayName("대기를 실패로 닫는 주기에 끊긴 적 없는 BMC 에 닿았거나 부르지 않았으면 적지 않는다")
    void closingCycleWritesNothingWithoutATurn() {
        journal.recordClosing(context(List.of()), BmcContactEffect.REACHED);
        journal.recordClosing(context(List.of(contactRow(FlashLedger.BMC_LOST))), BmcContactEffect.NONE);

        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
    }

    private FlashContext context(List<ProvisioningHistory> history) {
        return new FlashContext(server, progress, null, history, null, null, T);
    }

    private ProvisioningHistory contactRow(String origin) {
        return ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(origin, "사건"), T.minusMinutes(1));
    }

    private String writtenMeta() {
        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder).recordInstant(eq(server), eq(ProvisioningPhaseStep.BIOS_UPDATING),
                eq(ProvisioningStatus.SUCCEEDED), meta.capture(), eq(T));
        return meta.getValue();
    }
}
