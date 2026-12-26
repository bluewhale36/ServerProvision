package com.example.serverprovision.execution.engine;

import com.example.serverprovision.execution.engine.phase.PhaseExecutorRegistry;
import com.example.serverprovision.execution.engine.phase.PhaseHaltCause;
import com.example.serverprovision.execution.engine.phase.PhaseHalter;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willAnswer;

/** 멈춘 서버의 열린 기록과 워커의 대상을 실제 SQL 로 본다(HF71). 회수한 서버를 워커가 고르면 넘겨준 장비에 설정 명령이 나간다. */
@DataJpaTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@ActiveProfiles("repo-test")
@org.springframework.context.annotation.Import(PhaseHalter.class)
class PhaseHalterTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 26, 12, 0);

    @Autowired ProvisioningHistoryRepository histories;
    @Autowired ProvisioningProgressRepository progresses;
    @Autowired PhaseHalter halter;
    @Autowired EntityManager em;
    @MockitoBean PhaseExecutorRegistry registry;

    @Test
    @DisplayName("열린 기록을 단계와 상관없이 실패와 멈춘 까닭으로 닫고, 하던 일의 내용은 지우지 않는다")
    void closesEveryOpenRowAndKeepsItsContent() {
        GuestServer server = persistedServer();
        ProvisioningHistory diagnosing = open(server, ProvisioningPhaseStep.INFORMATION_COLLECTING, null);
        ProvisioningHistory setting = open(server, ProvisioningPhaseStep.BIOS_SETTING, "{\"origin\":\"setting\",\"target\":{\"BootMode\":\"UEFI\"}}");

        halter.halt(server, progressAt(server, ProvisioningPhaseStep.BIOS_SETTING), PhaseHaltCause.DECOMMISSIONED, T);
        // 까닭의 글은 다시 읽기 전에 본다. H2 는 JSON 열의 글자를 한 번 더 감싸 돌려준다(MariaDB 는 그대로).
        assertThat(List.of(diagnosing, setting)).extracting(ProvisioningHistory::displayNote).containsOnly("서버 회수");
        em.flush();
        em.clear();

        assertThat(histories.findAllByServerIdOrderByStartedAt(server.getId())).hasSize(2).allSatisfy(row -> {
            assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
            assertThat(row.getFinishedAt()).isEqualTo(T);
        });
        assertThat(histories.findById(setting.getId()).orElseThrow().getStatusMeta()).contains("BootMode");
        assertThat(histories.findById(diagnosing.getId()).orElseThrow().isOpen()).isFalse();
    }

    @Test
    @DisplayName("실행기가 자기 사유로 먼저 닫은 기록과 이미 끝난 기록은 건드리지 않는다. 다른 서버의 열린 기록도 그대로다")
    void leavesRowsClosedByTheExecutorAndOtherServers() {
        GuestServer server = persistedServer();
        GuestServer other = persistedServer();
        ProvisioningHistory install = open(server, ProvisioningPhaseStep.OS_INSTALLING, "{\"origin\":\"rhel\"}");
        ProvisioningHistory othersRow = open(other, ProvisioningPhaseStep.OS_INSTALLING, null);
        ProvisioningHistory done = ProvisioningHistory.instant(server, ProvisioningPhaseStep.DIAGNOSTIC_BOOTING,
                ProvisioningStatus.SUCCEEDED, null, T.minusHours(1));
        em.persist(done);
        willAnswer(call -> install.close(ProvisioningStatus.FAILED, "{\"reason\":\"DECOMMISSIONED\"}", T))
                .given(registry).notifyHalted(any(), any(), eq(PhaseHaltCause.DECOMMISSIONED), any());

        halter.halt(server, progressAt(server, ProvisioningPhaseStep.OS_INSTALLING), PhaseHaltCause.DECOMMISSIONED, T);

        assertThat(install.getStatusMeta()).isEqualTo("{\"reason\":\"DECOMMISSIONED\"}");
        assertThat(done.getStatus()).isEqualTo(ProvisioningStatus.SUCCEEDED);
        assertThat(othersRow.isOpen()).isTrue();
    }

    @Test
    @DisplayName("워커의 대상: 진행 중인 서버만이다. 회수, 실패한 서버와 다른 단계의 서버는 들지 않는다")
    void workerTargetsExcludeDecommissioned() {
        ProvisioningProgress running = persisted(progressAt(persistedServer(), ProvisioningPhaseStep.BIOS_SETTING));
        GuestServer recalledServer = persistedServer();
        persisted(progressAt(recalledServer, ProvisioningPhaseStep.BIOS_SETTING));
        recalledServer.decommission(T);
        persisted(progressAt(persistedServer(), ProvisioningPhaseStep.BIOS_SETTING)).markFailed(T);
        persisted(progressAt(persistedServer(), ProvisioningPhaseStep.OS_INSTALLING));

        assertThat(progresses.findAllRunningAt(List.of(ProvisioningPhaseStep.BIOS_SETTING, ProvisioningPhaseStep.BMC_SETTING)))
                .containsExactly(running);
    }

    private GuestServer persistedServer() {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        em.persist(server);
        return server;
    }

    private ProvisioningHistory open(GuestServer server, ProvisioningPhaseStep step, String meta) {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server, step, T.minusMinutes(5), meta);
        em.persist(row);
        return row;
    }

    private static ProvisioningProgress progressAt(GuestServer server, ProvisioningPhaseStep step) {
        ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(step).lastTransitionAt(T).build();
        progress.start(T);
        return progress;
    }

    private ProvisioningProgress persisted(ProvisioningProgress progress) {
        em.persist(progress);
        return progress;
    }
}
