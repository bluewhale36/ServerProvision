package com.example.serverprovision.execution.entity;

import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** E1-0b CP4 — RUNNING 열림/닫힘(DEC-3): 닫힘은 1회, 중복 닫힘 = no-op(false) 멱등의 실체. */
class ProvisioningHistoryTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 7, 18, 12, 0);
    private static final LocalDateTime T1 = T0.plusMinutes(3);

    private GuestServer guest() {
        return GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    }

    @Test
    @DisplayName("openRunning — RUNNING · startedAt 만 기록(finishedAt null)")
    void openRunning_opensLedgerRow() {
        ProvisioningHistory step = ProvisioningHistory.openRunning(guest(), ProvisioningPhaseStep.INFORMATION_COLLECTING, T0);
        assertThat(step.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(step.getStartedAt()).isEqualTo(T0);
        assertThat(step.getFinishedAt()).isNull();
        assertThat(step.getId()).isNotNull();
    }

    @Test
    @DisplayName("close — 종결 1회 기록(true), 중복 close 는 행 불변 + false (멱등)")
    void close_onceThenNoOp() {
        ProvisioningHistory step = ProvisioningHistory.openRunning(guest(), ProvisioningPhaseStep.INFORMATION_COLLECTING, T0);

        assertThat(step.close(ProvisioningStatus.FAILED, "{\"reason\":\"x\"}", T1)).isTrue();
        assertThat(step.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(step.getStatusMeta()).isEqualTo("{\"reason\":\"x\"}");
        assertThat(step.getFinishedAt()).isEqualTo(T1);

        // 중복 종료 보고 — 아무것도 바뀌지 않는다
        assertThat(step.close(ProvisioningStatus.SUCCEEDED, null, T1.plusMinutes(1))).isFalse();
        assertThat(step.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(step.getFinishedAt()).isEqualTo(T1);
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("isOperatorOrigin — 운영자 전환 행 판독(ES-2 D-5): 작성 상수와 같은 표식을 읽는다")
    void isOperatorOrigin_readsOperatorMeta() {
        GuestServer g = GuestServer.builder().id(java.util.UUID.randomUUID())
                .systemUUID(java.util.UUID.randomUUID()).build();
        ProvisioningHistory operator = ProvisioningHistory.instant(
                g, com.example.serverprovision.execution.enums.ProvisioningPhaseStep.INFORMATION_COLLECTING,
                com.example.serverprovision.execution.enums.ProvisioningStatus.FAILED,
                ProvisioningHistory.OPERATOR_ORIGIN_META, java.time.LocalDateTime.now());
        ProvisioningHistory guestReport = ProvisioningHistory.instant(
                g, com.example.serverprovision.execution.enums.ProvisioningPhaseStep.INFORMATION_COLLECTING,
                com.example.serverprovision.execution.enums.ProvisioningStatus.FAILED,
                "{\"reason\":\"disk\"}", java.time.LocalDateTime.now());
        org.assertj.core.api.Assertions.assertThat(operator.isOperatorOrigin()).isTrue();
        org.assertj.core.api.Assertions.assertThat(guestReport.isOperatorOrigin()).isFalse();
    }

    // ==== HF63 — 수동 실패 전환 표식 행의 겹침 ====================================

    private ProvisioningHistory operatorMark(GuestServer g, ProvisioningPhaseStep step, LocalDateTime at) {
        return ProvisioningHistory.instant(g, step, ProvisioningStatus.FAILED, ProvisioningHistory.OPERATOR_ORIGIN_META, at);
    }

    @Test
    @DisplayName("HF63 실행기가 같은 시각에 닫은 OS 설치 행이 있으면 표식 행은 겹친다(표에서 접는다), 닫힌 행 자신은 겹치지 않는다")
    void operatorMark_overlapsSameInstantClosedRow() {
        GuestServer g = guest();
        ProvisioningHistory serving = ProvisioningHistory.openRunning(g, ProvisioningPhaseStep.OS_INSTALLING, T0);
        serving.close(ProvisioningStatus.FAILED, "{\"origin\":\"rhel-install\",\"detail\":\"운영자 수동 실패 전환\"}", T1);
        ProvisioningHistory mark = operatorMark(g, ProvisioningPhaseStep.OS_INSTALLING, T1);
        List<ProvisioningHistory> history = List.of(serving, mark);

        assertThat(mark.isOperatorMarkOverlapping(history)).isTrue();
        assertThat(serving.isOperatorMarkOverlapping(history)).isFalse();
    }

    @Test
    @DisplayName("HF63 열린 행이 없는 단계의 표식 행, 시각이 다른 행만 있는 표식 행, 다른 단계의 같은 시각 행은 겹치지 않는다(표에 남는다)")
    void operatorMark_keptWhenAlone() {
        GuestServer g = guest();
        ProvisioningHistory alone = operatorMark(g, ProvisioningPhaseStep.INFORMATION_COLLECTING, T1);
        assertThat(alone.isOperatorMarkOverlapping(List.of(alone))).isFalse();

        ProvisioningHistory earlier = ProvisioningHistory.openRunning(g, ProvisioningPhaseStep.OS_INSTALLING, T0);
        earlier.close(ProvisioningStatus.FAILED, "{\"reason\":\"INSTALL_TIMEOUT\"}", T0.plusMinutes(1));
        ProvisioningHistory mark = operatorMark(g, ProvisioningPhaseStep.OS_INSTALLING, T1);
        assertThat(mark.isOperatorMarkOverlapping(List.of(earlier, mark))).isFalse();

        ProvisioningHistory otherPhase = ProvisioningHistory.instant(g, ProvisioningPhaseStep.INFORMATION_COLLECTING,
                ProvisioningStatus.SUCCEEDED, null, T1);
        assertThat(mark.isOperatorMarkOverlapping(List.of(otherPhase, mark))).isFalse();
    }
}
