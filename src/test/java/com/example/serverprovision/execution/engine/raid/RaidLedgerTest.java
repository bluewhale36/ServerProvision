package com.example.serverprovision.execution.engine.raid;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * E3.5-3 V2 보조 — 보류의 중복 억제, 동결의 재동결 억제, 최신 동결 조회. 30초 체크인이 같은 행을
 * 무한히 쌓지 않는 것과 검증이 옳은 동결본을 읽는 것이 여기서 고정된다.
 */
@ExtendWith(MockitoExtension.class)
class RaidLedgerTest {

    private static final UUID GUEST_ID = UUID.randomUUID();
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 8, 31, 17, 0);

    /** 큰따옴표, 역슬래시, 탭, 줄바꿈이 함께 든 사유. 글자를 이어 붙여 만든 JSON 을 깨는 글자들이다. */
    private static final String TRICKY = "storcli \"Controller\" C:\\tmp\t줄\n바꿈";

    @Mock ProvisioningHistoryRecorder recorder;
    @Mock ProvisioningHistoryRepository historyRepository;
    private final tools.jackson.databind.ObjectMapper objectMapper = new tools.jackson.databind.ObjectMapper();
    private RaidLedger ledger;

    @BeforeEach
    void setUp() {
        ledger = new RaidLedger(recorder, historyRepository, objectMapper);
    }

    private GuestServer guest() {
        return GuestServer.builder().id(GUEST_ID).systemUUID(UUID.randomUUID()).build();
    }

    private ProvisioningHistory row(ProvisioningStatus status, String meta) {
        if (status == ProvisioningStatus.RUNNING) {
            return ProvisioningHistory.openRunning(guest(), ProvisioningPhaseStep.RAID_APPLYING, NOW, meta);
        }
        return ProvisioningHistory.instant(guest(), ProvisioningPhaseStep.RAID_APPLYING, status, meta, NOW);
    }

    @Test
    @DisplayName("holdInstant — 최신 행이 같은 사유의 보류면 다시 남기지 않는다(중복 억제)")
    void holdInstant_suppressesDuplicate() {
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(
                GUEST_ID, ProvisioningPhaseStep.RAID_APPLYING))
                .willReturn(Optional.of(row(ProvisioningStatus.PENDING,
                        "{\"reason\":\"POLICY_UNDECIDED\",\"detail\":\"외부 볼륨 1개\"}")));

        ledger.holdInstant(guest(), ProvisioningPhaseStep.RAID_APPLYING,
                RaidLedger.POLICY_UNDECIDED, "외부 볼륨 1개", NOW);

        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("holdInstant — 사유가 다르거나 최신 행이 보류가 아니면 남긴다")
    void holdInstant_recordsWhenDifferent() {
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(
                GUEST_ID, ProvisioningPhaseStep.RAID_APPLYING))
                .willReturn(Optional.of(row(ProvisioningStatus.PENDING,
                        "{\"reason\":\"PLAN_REJECTED\",\"detail\":\"VOLUME_LIMIT\"}")));

        ledger.holdInstant(guest(), ProvisioningPhaseStep.RAID_APPLYING,
                RaidLedger.POLICY_UNDECIDED, "외부 볼륨 1개", NOW);

        verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.RAID_APPLYING),
                eq(ProvisioningStatus.PENDING), contains("POLICY_UNDECIDED"), eq(NOW));
    }

    @Test
    @DisplayName("freezePlanned — 최신 행이 동결(PENDING · PLANNED)이거나 집행 중(RUNNING)이면 재동결하지 않는다")
    void freezePlanned_suppressed() {
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(
                GUEST_ID, ProvisioningPhaseStep.RAID_APPLYING))
                .willReturn(Optional.of(row(ProvisioningStatus.PENDING, "{\"reason\":\"PLANNED\",\"plan\":{}}")))
                .willReturn(Optional.of(row(ProvisioningStatus.RUNNING, null)));

        ledger.freezePlanned(guest(), "{}", NOW);
        ledger.freezePlanned(guest(), "{}", NOW);

        verify(recorder, never()).recordInstant(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("freezePlanned — 직전 집행이 실패했으면 새 동결을 남긴다(V8 재시도)")
    void freezePlanned_recordsAfterFailure() {
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(
                GUEST_ID, ProvisioningPhaseStep.RAID_APPLYING))
                .willReturn(Optional.of(row(ProvisioningStatus.FAILED,
                        "{\"reason\":\"CREATE_REJECTED\",\"detail\":\"rc=255\"}")));

        ledger.freezePlanned(guest(), "{\"volumes\":[]}", NOW);

        verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.RAID_APPLYING),
                eq(ProvisioningStatus.PENDING), contains("\"plan\":{\"volumes\":[]}"), eq(NOW));
    }

    @Test
    @DisplayName("latestFrozenPlanMeta — 여러 행 중 마지막 PLANNED 를 고른다")
    void latestFrozenPlanMeta_picksLastPlanned() {
        given(historyRepository.findAllByServerIdOrderByStartedAt(GUEST_ID)).willReturn(List.of(
                row(ProvisioningStatus.PENDING, "{\"reason\":\"PLANNED\",\"plan\":{\"old\":1}}"),
                row(ProvisioningStatus.FAILED, "{\"reason\":\"CREATE_REJECTED\",\"detail\":\"x\"}"),
                row(ProvisioningStatus.PENDING, "{\"reason\":\"PLANNED\",\"plan\":{\"new\":2}}")));

        assertThat(ledger.latestFrozenPlanMeta(GUEST_ID)).hasValueSatisfying(meta ->
                assertThat(meta).contains("\"new\":2"));
    }

    @Test
    @DisplayName("failInstant — 지정 step 으로 FAILED 단발 + 실패 신호")
    void failInstant_recordsAndMarksFailed() {
        ProvisioningProgress progress = mock(ProvisioningProgress.class);

        ledger.failInstant(guest(), progress, ProvisioningPhaseStep.RAID_VERIFYING,
                RaidLedger.RESULT_MISMATCH, "볼륨 수 불일치", NOW);

        verify(recorder).recordInstant(any(), eq(ProvisioningPhaseStep.RAID_VERIFYING),
                eq(ProvisioningStatus.FAILED), contains("RESULT_MISMATCH"), eq(NOW));
        verify(progress).markFailed(NOW);
    }

    @Test
    @DisplayName("awaitingVerification — 성공 집행 뒤 검증 행이 없으면 true, 그 뒤 검증(실패 포함)이 있으면 false, 집행 실패면 false(HF15-2)")
    void awaitingVerification_truthTable() {
        ProvisioningHistory applied = ProvisioningHistory.openRunning(guest(), ProvisioningPhaseStep.RAID_APPLYING, NOW);
        applied.close(ProvisioningStatus.SUCCEEDED, null, NOW.plusMinutes(1));
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(GUEST_ID, ProvisioningPhaseStep.RAID_APPLYING))
                .willReturn(Optional.of(applied));

        // 검증 행 없음 → 재채집 지시 대상
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(GUEST_ID, ProvisioningPhaseStep.RAID_VERIFYING))
                .willReturn(Optional.empty());
        assertThat(ledger.awaitingVerification(GUEST_ID)).isTrue();

        // 집행 뒤 검증이 실패로 닫힘 → 재시도는 새 계획으로 다시 집행해야 하므로 false
        ProvisioningHistory verified = ProvisioningHistory.instant(guest(), ProvisioningPhaseStep.RAID_VERIFYING,
                ProvisioningStatus.FAILED, "{\"reason\":\"RESULT_MISMATCH\"}", NOW.plusMinutes(2));
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(GUEST_ID, ProvisioningPhaseStep.RAID_VERIFYING))
                .willReturn(Optional.of(verified));
        assertThat(ledger.awaitingVerification(GUEST_ID)).isFalse();

        // 검증 행이 아직 열려 있음(RUNNING · 재채집 중) → 결과가 아니므로 계속 true(같은 지시)
        ProvisioningHistory openVerify = ProvisioningHistory.openRunning(guest(), ProvisioningPhaseStep.RAID_VERIFYING, NOW.plusMinutes(2));
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(GUEST_ID, ProvisioningPhaseStep.RAID_VERIFYING))
                .willReturn(Optional.of(openVerify));
        assertThat(ledger.awaitingVerification(GUEST_ID)).isTrue();

        // 옛 검증(이전 회차)만 있고 그 뒤 새 집행이 성공 → true
        ProvisioningHistory oldVerify = ProvisioningHistory.instant(guest(), ProvisioningPhaseStep.RAID_VERIFYING,
                ProvisioningStatus.FAILED, null, NOW.minusHours(1));
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(GUEST_ID, ProvisioningPhaseStep.RAID_VERIFYING))
                .willReturn(Optional.of(oldVerify));
        assertThat(ledger.awaitingVerification(GUEST_ID)).isTrue();

        // 최신 집행이 실패 → false
        ProvisioningHistory failedApply = ProvisioningHistory.openRunning(guest(), ProvisioningPhaseStep.RAID_APPLYING, NOW);
        failedApply.close(ProvisioningStatus.FAILED, null, NOW.plusMinutes(1));
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(GUEST_ID, ProvisioningPhaseStep.RAID_APPLYING))
                .willReturn(Optional.of(failedApply));
        assertThat(ledger.awaitingVerification(GUEST_ID)).isFalse();
    }

    @Test
    @DisplayName("failInstant: 사유에 큰따옴표, 역슬래시, 탭, 줄바꿈이 있어도 JSON 으로 읽히고 같은 문장이 나온다")
    void failInstant_survivesTrickyDetail() {
        ledger.failInstant(guest(), mock(ProvisioningProgress.class), ProvisioningPhaseStep.RAID_VERIFYING,
                RaidLedger.RESULT_MISMATCH, TRICKY, NOW);

        tools.jackson.databind.JsonNode meta = recordedMeta(ProvisioningPhaseStep.RAID_VERIFYING, ProvisioningStatus.FAILED);
        assertThat(meta.path("reason").asString()).isEqualTo(RaidLedger.RESULT_MISMATCH);
        assertThat(meta.path("detail").asString()).isEqualTo(TRICKY);
    }

    @Test
    @DisplayName("holdInstant: 사유에 큰따옴표, 역슬래시, 탭, 줄바꿈이 있어도 JSON 으로 읽히고 같은 문장이 나온다")
    void holdInstant_survivesTrickyDetail() {
        given(historyRepository.findFirstByGuestServer_IdAndStepCodeOrderByCreatedAtDesc(
                GUEST_ID, ProvisioningPhaseStep.RAID_APPLYING)).willReturn(Optional.empty());

        ledger.holdInstant(guest(), ProvisioningPhaseStep.RAID_APPLYING, RaidLedger.PLAN_REJECTED, TRICKY, NOW);

        tools.jackson.databind.JsonNode meta = recordedMeta(ProvisioningPhaseStep.RAID_APPLYING, ProvisioningStatus.PENDING);
        assertThat(meta.path("reason").asString()).isEqualTo(RaidLedger.PLAN_REJECTED);
        assertThat(meta.path("detail").asString()).isEqualTo(TRICKY);
    }

    @Test
    @DisplayName("해석하지 못한 진단 보고의 사유는 해석기의 예외 문장이고 줄바꿈이 든다. 그 사유도 기록으로 저장할 수 있다")
    void failInstant_acceptsUnparsableReportMessage() {
        // storcli 가 JSON 대신 글자로 답한 경우다. 해석기는 JSON 도구의 예외 문장을 사유에 그대로 싣는다.
        String notJson = Base64.getEncoder().encodeToString("Controller = 0\nStatus = Failure".getBytes(StandardCharsets.UTF_8));
        String lspci = Base64.getEncoder().encodeToString(
                "c6:00.0 RAID bus controller [0104]: Broadcom [1000:0017]\n\tSubsystem: Broadcom [1000:9361]".getBytes(StandardCharsets.UTF_8));
        String envelope = "{\"tool\":\"storcli64\",\"lspci_b64\":\"" + lspci + "\",\"pd_b64\":\"" + notJson
                + "\",\"vd_b64\":\"" + notJson + "\",\"c0_b64\":\"" + notJson + "\"}";
        RaidInventoryParser.ReportUnparsableException unparsable = catchThrowableOfType(
                RaidInventoryParser.ReportUnparsableException.class, () -> new RaidInventoryParser(objectMapper).parse(envelope));
        assertThat(unparsable.getMessage()).contains("\n");

        ledger.failInstant(guest(), mock(ProvisioningProgress.class), ProvisioningPhaseStep.RAID_INVENTORY_COLLECTING,
                RaidLedger.REPORT_UNPARSABLE, unparsable.getMessage(), NOW);

        assertThat(recordedMeta(ProvisioningPhaseStep.RAID_INVENTORY_COLLECTING, ProvisioningStatus.FAILED)
                .path("detail").asString()).isEqualTo(unparsable.getMessage());
    }

    @Test
    @DisplayName("평범한 사유의 기록은 종전과 글자까지 같다. 사유가 없으면 빈 글자를 적는다")
    void plainDetailKeepsTheLegacyShape() {
        ProvisioningProgress progress = mock(ProvisioningProgress.class);
        ledger.failInstant(guest(), progress, ProvisioningPhaseStep.RAID_VERIFYING, RaidLedger.RESULT_MISMATCH, "볼륨 수 불일치", NOW);
        ledger.failInstant(guest(), progress, ProvisioningPhaseStep.RAID_VERIFYING, RaidLedger.RESULT_MISMATCH, null, NOW);

        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder, org.mockito.Mockito.times(2)).recordInstant(any(), any(), any(), meta.capture(), any());
        assertThat(meta.getAllValues()).containsExactly(
                "{\"reason\":\"RESULT_MISMATCH\",\"detail\":\"볼륨 수 불일치\"}",
                "{\"reason\":\"RESULT_MISMATCH\",\"detail\":\"\"}");
    }

    /** 원장이 남긴 기록의 상세를 JSON 으로 읽는다. JSON 이 아니면 여기서 실패한다. */
    private tools.jackson.databind.JsonNode recordedMeta(ProvisioningPhaseStep step, ProvisioningStatus status) {
        ArgumentCaptor<String> meta = ArgumentCaptor.forClass(String.class);
        verify(recorder).recordInstant(any(), eq(step), eq(status), meta.capture(), eq(NOW));
        return objectMapper.readTree(meta.getValue());
    }
}
