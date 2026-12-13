package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.WorkerObservations;
import com.example.serverprovision.execution.engine.firmware.step.FlashContext;
import com.example.serverprovision.execution.engine.firmware.step.PollFlashTaskStep;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.execution.service.ImagePullState;
import com.example.serverprovision.global.redfish.RedfishTarget;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 굽기 요청이 시작 기록의 커밋 뒤에만 나가고, 그 결과가 새 트랜잭션으로 적히는지를 실제 트랜잭션과 실제 DB 로 확인한다.
 * 커밋의 앞뒤와 되돌림은 mock 으로 볼 수 없다. 테스트가 트랜잭션을 직접 열고 닫으려고 테스트 전체의 트랜잭션을 끈다.
 */
@DataJpaTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@ActiveProfiles("repo-test")
@Import({FlashRequestSender.class, FlashRequestSettlement.class, FlashLedger.class, ProvisioningHistoryRecorder.class,
        FlashRequestAfterCommitJpaTest.Fixtures.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FlashRequestAfterCommitJpaTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 4, 18, 0);
    private static final String TASK = "/redfish/v1/TaskService/TaskMonitors/14";
    private static final String FOUND_TASK = "/redfish/v1/TaskService/Tasks/7";

    @TestConfiguration
    static class Fixtures {
        @Bean
        Clock clock() {
            return Clock.systemDefaultZone();
        }

        @Bean
        FirmwareImageTokenRegistry tokenRegistry() {
            return new FirmwareImageTokenRegistry("http://server");
        }
    }

    @Autowired PlatformTransactionManager transactionManager;
    @Autowired EntityManager em;
    @Autowired ApplicationEventPublisher events;
    @Autowired FlashLedger ledger;
    @Autowired FirmwareImageTokenRegistry tokenRegistry;
    @Autowired ProvisioningHistoryRepository historyRepository;
    @Autowired ProvisioningProgressRepository progressRepository;

    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicBoolean startRowCommittedAtRequest = new AtomicBoolean();
    /** 모의 BMC 가 받은 이미지 URL 의 토큰. BMC 가 이미지를 당겨 가는 것을 재연할 때 쓴다. */
    private final java.util.concurrent.atomic.AtomicReference<UUID> issuedToken = new java.util.concurrent.atomic.AtomicReference<>();
    private TransactionTemplate tx;
    private UUID serverId;
    private UUID startRowId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        // MariaDB 의 json 칸은 글자 칸이라 넣은 글자가 그대로 돌아온다. H2 는 글자를 JSON 문자열로 감싸 저장해
        // 다시 읽은 기록의 상세가 해석되지 않는다. 시험 DB 의 그 칸을 글자 칸으로 바꿔 MariaDB 와 맞춘다.
        tx.executeWithoutResult(status -> em.createNativeQuery(
                "alter table provisioning_history alter column status_meta set data type varchar(4000)").executeUpdate());
    }

    @AfterEach
    void cleanUp() {
        tx.executeWithoutResult(status -> {
            em.createNativeQuery("delete from provisioning_history").executeUpdate();
            em.createNativeQuery("delete from provisioning_progress").executeUpdate();
            em.createNativeQuery("delete from guest_server").executeUpdate();
        });
    }

    @Test
    @DisplayName("요청은 시작 기록이 커밋된 뒤에 나간다. 받아들여지면 작업 경로가 그 기록에 남는다")
    void requestLeavesAfterTheStartRowIsCommitted() {
        answerRequestWith(new FlashRequestOutcome.Accepted(TASK));

        tx.executeWithoutResult(status -> {
            recordStart();
            // 같은 트랜잭션 안에서는 아직 나가지 않는다.
            assertThat(requests).hasValue(0);
        });

        assertThat(requests).hasValue(1);
        assertThat(startRowCommittedAtRequest).isTrue();
        ProvisioningHistory saved = historyRepository.findById(startRowId).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(saved.flashTaskPath()).isEqualTo(TASK);
    }

    @Test
    @DisplayName("시작 기록이 커밋되지 못하면 요청이 나가지 않는다")
    void noRequestWhenTheStartRowIsRolledBack() {
        answerRequestWith(new FlashRequestOutcome.Accepted(TASK));

        tx.executeWithoutResult(status -> {
            recordStart();
            status.setRollbackOnly();
        });

        assertThat(requests).hasValue(0);
        assertThat(historyRepository.findById(startRowId)).isEmpty();
    }

    @Test
    @DisplayName("요청이 거절되면 시작 기록이 실패로 닫히고 프로비저닝도 실패가 된다. 그 결과가 커밋돼 남는다")
    void rejectedRequestIsCommittedAsFailure() {
        answerRequestWith(new FlashRequestOutcome.Refused());

        tx.executeWithoutResult(status -> recordStart());

        ProvisioningHistory saved = historyRepository.findById(startRowId).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(saved.flashFailureReason()).isEqualTo(FlashLedger.FLASH_EXCEPTION);
        assertThat(saved.flashResourceName()).isEqualTo("MS73-HB1 BIOS");
        assertThat(progressRepository.findByGuestServer_Id(serverId).orElseThrow().isFailed()).isTrue();
    }

    @Test
    @DisplayName("결과를 적지 못한 시작 기록은 작업 경로 없이 열린 채 남는다. 다음 주기들은 다시 보내지 않고, 굽기 시한이 지나면 실패로 닫는다")
    void unsettledStartRowIsNeverResentAndIsClosedAfterTheLimit() {
        given(provider.startFlash(any(), any(), any())).willAnswer(call -> {
            requests.incrementAndGet();
            throw new IllegalStateException("요청을 보내다 끊겼다");
        });
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.undetermined());

        // 커밋이 끝난 뒤의 실패는 주기의 호출자에게 올라오지 않는다.
        tx.executeWithoutResult(status -> recordStart());

        ProvisioningHistory unsettled = historyRepository.findById(startRowId).orElseThrow();
        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(unsettled.flashTaskPath()).isEmpty();

        // 다음 주기. 굽기 시한 안이다. 기록을 열어 둔 채 기다린다.
        runPollCycleAt(T.plusSeconds(10));

        assertThat(requests).hasValue(1);
        assertThat(historyRepository.findById(startRowId).orElseThrow().getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(progressRepository.findByGuestServer_Id(serverId).orElseThrow().isFailed()).isFalse();

        // 굽기 시한이 지난 뒤의 주기. 실패로 닫는다.
        runPollCycleAt(T.plusMinutes(16));

        assertThat(requests).hasValue(1);
        ProvisioningHistory closed = historyRepository.findById(startRowId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(closed.flashFailureReason()).isEqualTo(FlashLedger.FLASH_UNSETTLED);
        assertThat(progressRepository.findByGuestServer_Id(serverId).orElseThrow().isFailed()).isTrue();
    }

    @Test
    @DisplayName("응답을 받지 못한 요청의 시작 기록은 열린 채 커밋돼 남는다. 다음 주기가 BMC 에서 찾은 작업 경로를 적어 커밋한다")
    void unansweredRequestIsResumedWithTheTaskFoundOnTheBmc() {
        answerRequestWith(new FlashRequestOutcome.Unanswered());
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.found(FOUND_TASK));
        given(provider.pollTask(any(), eq(FOUND_TASK))).willReturn(FlashTaskState.RUNNING);

        tx.executeWithoutResult(status -> recordStart());

        ProvisioningHistory unsettled = historyRepository.findById(startRowId).orElseThrow();
        assertThat(unsettled.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(unsettled.flashTaskPath()).isEmpty();
        assertThat(progressRepository.findByGuestServer_Id(serverId).orElseThrow().isFailed()).isFalse();
        // 거절이 아니므로 토큰이 살아 있다. BMC 가 이미지를 당겨 갈 수 있다.
        assertThat(tokenRegistry.pullStateOf(serverId, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.ISSUED);

        runPollCycleAt(T.plusSeconds(10));

        assertThat(requests).hasValue(1);
        ProvisioningHistory resumed = historyRepository.findById(startRowId).orElseThrow();
        assertThat(resumed.getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(resumed.flashTaskPath()).isEqualTo(FOUND_TASK);

        // 그다음 주기는 적힌 경로로 진행을 읽는다.
        runPollCycleAt(T.plusSeconds(20));

        verify(provider).pollTask(any(), eq(FOUND_TASK));
        assertThat(historyRepository.findById(startRowId).orElseThrow().getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
    }

    @Test
    @DisplayName("응답을 받지 못했고 접수 확인 창 뒤에도 BMC 에 진행 중인 Task 와 이미지 요청이 없으면 굽지 못한 실패로 닫혀 커밋된다")
    void unansweredRequestIsClosedAsNotStartedAfterTheWindow() {
        answerRequestWith(new FlashRequestOutcome.Unanswered());
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.noneActive());

        tx.executeWithoutResult(status -> recordStart());
        // 접수 확인 창 3 분 안이다. 닫지 않는다.
        runPollCycleAt(T.plusMinutes(2));
        assertThat(historyRepository.findById(startRowId).orElseThrow().getStatus()).isEqualTo(ProvisioningStatus.RUNNING);

        runPollCycleAt(T.plusMinutes(4));

        ProvisioningHistory closed = historyRepository.findById(startRowId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(closed.flashFailureReason()).isEqualTo(FlashLedger.FLASH_EXCEPTION);
        assertThat(closed.flashTaskPath()).isNullOrEmpty();
        assertThat(progressRepository.findByGuestServer_Id(serverId).orElseThrow().isFailed()).isTrue();
        assertThat(tokenRegistry.pullStateOf(serverId, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.NO_TOKEN);
        assertThat(requests).hasValue(1);
    }

    @Test
    @DisplayName("BMC 가 이미지를 당겨 갔으면 진행 중인 Task 가 없어도 굽지 못한 실패로 닫지 않는다")
    void pulledImageKeepsTheUnansweredRequestOpen() {
        answerRequestWith(new FlashRequestOutcome.Unanswered());
        given(provider.findActiveFlashTask(any())).willReturn(FlashTaskLookup.noneActive());

        tx.executeWithoutResult(status -> recordStart());
        tokenRegistry.pull(issuedToken.get());

        runPollCycleAt(T.plusMinutes(4));

        assertThat(historyRepository.findById(startRowId).orElseThrow().getStatus()).isEqualTo(ProvisioningStatus.RUNNING);
        assertThat(progressRepository.findByGuestServer_Id(serverId).orElseThrow().isFailed()).isFalse();
    }

    /** 진행을 읽는 행이 맡는 한 주기를 그 시각으로 돌린다. 열린 굽기 기록이 있으면 이 행이 맞는다. */
    private void runPollCycleAt(LocalDateTime now) {
        tx.executeWithoutResult(status -> {
            ProvisioningProgress progress = progressRepository.findByGuestServer_Id(serverId).orElseThrow();
            List<ProvisioningHistory> history = historyRepository.findAllByServerIdOrderByStartedAt(serverId);
            FlashContext context = new FlashContext(progress.getGuestServer(), progress, null, history, null, provider, now);
            FlashTimeoutPolicy timeoutPolicy = new FlashTimeoutPolicy(new MockEnvironment());
            PollFlashTaskStep row2 = new PollFlashTaskStep(timeoutPolicy, ledger, tokenRegistry, new WorkerObservations(),
                    new FlashProgressBoard(), new FlashRequestConfirmation(timeoutPolicy, tokenRegistry),
                    new BmcContactJournal(new BmcContactBoard(new MockEnvironment()), ledger));
            assertThat(row2.matches(context)).isTrue();
            row2.execute(context);
        });
    }

    @Test
    @DisplayName("HF48-3 같은 주기에 쓴 사건 줄은 시작 시각이 같다. 세부 단계의 순서는 쓴 순서를 따른다")
    void rowsOfTheSameCycleComeBackInTheOrderWritten() throws InterruptedException {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).name("hf48-3").build();
        ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(ProvisioningPhaseStep.BMC_UPDATING).lastTransitionAt(T).build();
        progress.start(T);
        tx.executeWithoutResult(status -> {
            em.persist(server);
            em.persist(progress);
        });
        // 한 주기에 복구 줄, 반영 확인 줄을 차례로 쓴다. 다음 주기의 줄은 시작 시각이 늦다.
        for (FlashEvent event : List.of(FlashEvent.BMC_RECOVERED, FlashEvent.VERIFIED)) {
            tx.executeWithoutResult(status -> ledger.event(server, progress, event, event.name(), T));
            Thread.sleep(5);   // 생성 시각이 갈리게 한다
        }
        tx.executeWithoutResult(status -> ledger.event(server, progress, FlashEvent.POWER_ON, "뒤 주기", T.plusSeconds(10)));
        tx.executeWithoutResult(status -> ledger.event(server, progress, FlashEvent.POWER_OFF, "앞 주기", T.minusSeconds(10)));

        List<ProvisioningHistory> rows = historyRepository.findAllByServerIdOrderByStartedAt(server.getId());

        assertThat(rows).extracting(ProvisioningHistory::flashFailureReason)
                .containsExactly(FlashLedger.POWER_OFF, FlashLedger.BMC_RECOVERED, FlashLedger.VERIFIED, FlashLedger.POWER_ON);
    }

    /** 굽기 행이 한 주기에 하는 일을 한다. 서버와 진행을 두고, 굽기 시작 기록을 열고, 그 기록의 요청을 커밋 뒤로 넘긴다. */
    private void recordStart() {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).name("hf42").build();
        em.persist(server);
        ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(T).build();
        progress.start(T);
        progress.positionAt(ProvisioningPhaseStep.BIOS_UPDATING, T);
        em.persist(progress);
        ProvisioningHistory row = ledger.openFlash(server, FirmwareAxis.BIOS,
                AxisResolution.selected(3L, "MS73-HB1 BIOS", "F46", "/opt/fw/bios/image.RBU"), T);
        serverId = server.getId();
        startRowId = row.getId();
        events.publishEvent(new FlashStartRecordedEvent(row.getId(), server.getId(), FirmwareAxis.BIOS, provider,
                new RedfishTarget("10.10.0.51", "BOARD-SERIAL"), Path.of("/opt/fw/bios/image.RBU"), "MS73-HB1 BIOS (F46)"));
    }

    /** 모의 BMC. 요청을 받는 그때 시작 기록이 다른 트랜잭션에서 보이는지, 곧 커밋됐는지를 함께 적는다. */
    private void answerRequestWith(FlashRequestOutcome outcome) {
        TransactionTemplate separate = new TransactionTemplate(transactionManager);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        given(provider.startFlash(any(), any(), any())).willAnswer(call -> {
            requests.incrementAndGet();
            startRowCommittedAtRequest.set(Boolean.TRUE.equals(
                    separate.execute(status -> historyRepository.findById(startRowId).isPresent())));
            String[] segments = call.<String>getArgument(2).split("/");
            issuedToken.set(UUID.fromString(segments[segments.length - 2]));
            return outcome;
        });
    }
}
