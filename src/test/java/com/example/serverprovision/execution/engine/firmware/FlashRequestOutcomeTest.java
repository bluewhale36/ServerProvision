package com.example.serverprovision.execution.engine.firmware;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** 굽기 요청의 결과 셋이 정산을 어떻게 부르는가. 미수신은 아무것도 부르지 않는다. */
class FlashRequestOutcomeTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 10, 21, 0);
    private static final String TASK = "/redfish/v1/TaskService/TaskMonitors/14";

    private final List<String> settled = new ArrayList<>();
    private final FlashRequestSettler<String> settler = new FlashRequestSettler<>() {
        @Override public void accepted(String recorded, String taskPath) { settled.add(recorded + " accepted " + taskPath); }
        @Override public void rejected(String recorded, LocalDateTime now) { settled.add(recorded + " rejected " + now); }
    };

    @Test
    @DisplayName("접수는 받은 작업 경로를 적게 하고, 거절은 그 시각으로 닫게 한다")
    void acceptedAndRefusedSettle() {
        new FlashRequestOutcome.Accepted(TASK).settle(settler, "기록", NOW);
        new FlashRequestOutcome.Refused().settle(settler, "기록", NOW);

        assertThat(settled).containsExactly("기록 accepted " + TASK, "기록 rejected " + NOW);
    }

    @Test
    @DisplayName("미수신은 아무것도 적지 않는다. 기록이 작업 경로 없이 열린 채 남아야 다음 주기가 BMC 를 조회한다")
    void unansweredSettlesNothing() {
        new FlashRequestOutcome.Unanswered().settle(settler, "기록", NOW);

        assertThat(settled).isEmpty();
    }

    @Test
    @DisplayName("2xx 응답에 작업 경로가 있으면 접수다. 없거나 비어 있으면 거절이 아니라 미수신이다")
    void taskPathDecidesBetweenAcceptedAndUnanswered() {
        assertThat(FlashRequestOutcome.ofTaskPath(Optional.of(TASK))).isEqualTo(new FlashRequestOutcome.Accepted(TASK));
        assertThat(FlashRequestOutcome.ofTaskPath(Optional.empty())).isInstanceOf(FlashRequestOutcome.Unanswered.class);
        assertThat(FlashRequestOutcome.ofTaskPath(Optional.of(" "))).isInstanceOf(FlashRequestOutcome.Unanswered.class);
    }

    @Test
    @DisplayName("조회 결과 셋 가운데 굽는 중이 아니라는 증거가 되는 것은 '진행 중인 Task 없음' 하나다")
    void onlyNoneActiveProvesIdle() {
        assertThat(FlashTaskLookup.noneActive().provesIdle()).isTrue();
        assertThat(FlashTaskLookup.undetermined().provesIdle()).isFalse();
        assertThat(FlashTaskLookup.found(TASK).provesIdle()).isFalse();
        assertThat(FlashTaskLookup.found(TASK).activeTaskPath()).contains(TASK);
        assertThat(FlashTaskLookup.noneActive().activeTaskPath()).isEmpty();
    }
}
