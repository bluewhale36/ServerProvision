package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.firmware.step.BeginFlashStep;
import com.example.serverprovision.execution.engine.firmware.step.FlashContext;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningMotion;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.global.redfish.RedfishResetType;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 착수 전 대기에서 운영자의 조작과 굽기 워커의 착수가 겹칠 때, 진행 기록의 버전 충돌이 전원 차단을 막는지를 실제 DB 로 본다.
 * 워커가 진행을 읽은 뒤 운영자 쪽 트랜잭션이 먼저 커밋하는 순서를, 바깥 트랜잭션 안에서 새 트랜잭션을 열어 만든다.
 */
@DataJpaTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@ActiveProfiles("repo-test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FlashStartRaceJpaTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 13, 14, 0);

    @Autowired PlatformTransactionManager transactionManager;
    @Autowired EntityManager em;
    @Autowired ProvisioningProgressRepository progressRepository;

    private final BmcIdentityGuard guard = mock(BmcIdentityGuard.class);
    private final RedfishPowerService powerService = mock(RedfishPowerService.class);
    private final FlashLedger ledger = mock(FlashLedger.class);
    private TransactionTemplate workerTx;
    private TransactionTemplate otherTx;
    private UUID serverId;
    private UUID progressId;

    @BeforeEach
    void setUp() {
        workerTx = new TransactionTemplate(transactionManager);
        otherTx = new TransactionTemplate(transactionManager);
        otherTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        given(guard.confirm(any(), any())).willReturn(true);
        given(powerService.reset(any(), any())).willReturn(PowerControlResult.sent(RedfishPowerState.OFF, "차단"));
        workerTx.executeWithoutResult(status -> {
            GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).name("hf48").build();
            em.persist(server);
            ProvisioningProgress progress = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                    .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(T).build();
            progress.start(T);
            em.persist(progress);
            serverId = server.getId();
            progressId = progress.getId();
        });
    }

    @AfterEach
    void cleanUp() {
        workerTx.executeWithoutResult(status -> {
            em.createNativeQuery("delete from provisioning_progress").executeUpdate();
            em.createNativeQuery("delete from guest_server").executeUpdate();
        });
    }

    /** 워커의 한 바퀴. 진행을 읽고, 그 사이에 다른 트랜잭션이 끼어든 뒤, 착수 행을 실행한다. */
    private void workerBeginsAfter(Runnable interleaved) {
        workerTx.executeWithoutResult(status -> {
            ProvisioningProgress progress = progressRepository.findByGuestServer_Id(serverId).orElseThrow();
            interleaved.run();
            new BeginFlashStep(guard, progressRepository, powerService, ledger).execute(
                    new FlashContext(progress.getGuestServer(), progress, null, List.of(), null, null, T.plusSeconds(10)));
        });
    }

    private ProvisioningProgress reloaded() {
        return workerTx.execute(status -> progressRepository.findById(progressId).orElseThrow());
    }

    @Test
    @DisplayName("끼어드는 조작이 없으면 진행 기록을 확정하고 전원을 끊는다")
    void withoutInterferenceBeginPowersOff() {
        workerBeginsAfter(() -> { });

        verify(powerService).reset(any(), eq(RedfishResetType.FORCE_OFF));
        assertThat(reloaded().getMotion()).isEqualTo(ProvisioningMotion.STEP_RUNNING);
    }

    @Test
    @DisplayName("운영자의 수동 실패 전환이 먼저 커밋되면 워커의 착수는 버전 충돌로 멈추고 전원 차단이 나가지 않는다")
    void operatorStopFirstPreventsPowerOff() {
        assertThatThrownBy(() -> workerBeginsAfter(() -> otherTx.executeWithoutResult(status ->
                progressRepository.findByGuestServer_Id(serverId).orElseThrow().markFailedManually(T.plusSeconds(5)))))
                .isInstanceOf(OptimisticLockingFailureException.class);

        verify(powerService, never()).reset(any(), any());
        ProvisioningProgress saved = reloaded();
        assertThat(saved.isFailed()).isTrue();
        assertThat(saved.getMotion()).isNull();
    }

    @Test
    @DisplayName("회수가 먼저 커밋되면 진행 기록의 버전이 올라 워커의 착수가 멈추고 전원 차단이 나가지 않는다")
    void recallFirstPreventsPowerOff() {
        // 회수 서비스와 같은 순서다. 진행을 먼저 읽어 판정한 뒤 잠근다.
        assertThatThrownBy(() -> workerBeginsAfter(() -> otherTx.executeWithoutResult(status -> {
            ProvisioningProgress read = progressRepository.findByGuestServer_Id(serverId).orElseThrow();
            progressRepository.forceVersionIncrement(read);
        }))).isInstanceOf(OptimisticLockingFailureException.class);

        verify(powerService, never()).reset(any(), any());
        assertThat(reloaded().getMotion()).isEqualTo(ProvisioningMotion.AWAITING_BOOT);
    }

    @Test
    @DisplayName("워커가 먼저 착수해 커밋했으면 그 전에 읽은 진행으로 그만두려는 운영자 쪽이 버전 충돌로 거절된다")
    void workerFirstRejectsTheStaleOperatorStop() {
        assertThatThrownBy(() -> workerTx.executeWithoutResult(status -> {
            ProvisioningProgress operatorCopy = progressRepository.findByGuestServer_Id(serverId).orElseThrow();
            otherTx.executeWithoutResult(inner -> progressRepository.findByGuestServer_Id(serverId).orElseThrow()
                    .positionAt(ProvisioningPhaseStep.BIOS_UPDATING, T.plusSeconds(5)));
            operatorCopy.markFailedManually(T.plusSeconds(6));
            progressRepository.flush();
        })).isInstanceOf(OptimisticLockingFailureException.class);

        ProvisioningProgress saved = reloaded();
        assertThat(saved.isFailed()).isFalse();
        assertThat(saved.getMotion()).isEqualTo(ProvisioningMotion.STEP_RUNNING);
    }

    @Test
    @DisplayName("워커가 먼저 착수해 커밋했으면 그 전에 읽은 진행으로 회수하려는 쪽이 버전 충돌로 거절된다")
    void workerFirstRejectsTheStaleRecall() {
        assertThatThrownBy(() -> workerTx.executeWithoutResult(status -> {
            ProvisioningProgress recallCopy = progressRepository.findByGuestServer_Id(serverId).orElseThrow();
            otherTx.executeWithoutResult(inner -> progressRepository.findByGuestServer_Id(serverId).orElseThrow()
                    .positionAt(ProvisioningPhaseStep.BIOS_UPDATING, T.plusSeconds(5)));
            progressRepository.forceVersionIncrement(recallCopy);
        })).isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(reloaded().getMotion()).isEqualTo(ProvisioningMotion.STEP_RUNNING);
    }

    @Test
    @DisplayName("HF48-2 워커의 자원 대기 진입과 운영자의 수동 실패 전환이 겹치면 늦게 커밋하는 쪽이 버전 충돌로 진다")
    void workerHoldEntryAndOperatorStopDoNotBothApply() {
        assertThatThrownBy(() -> workerTx.executeWithoutResult(status -> {
            ProvisioningProgress workerCopy = progressRepository.findByGuestServer_Id(serverId).orElseThrow();
            otherTx.executeWithoutResult(inner -> progressRepository.findByGuestServer_Id(serverId).orElseThrow()
                    .markFailedManually(T.plusSeconds(5)));
            workerCopy.holdForShortage(T.plusSeconds(6));
            progressRepository.flush();
        })).isInstanceOf(OptimisticLockingFailureException.class);

        ProvisioningProgress saved = reloaded();
        assertThat(saved.isFailed()).isTrue();
        assertThat(saved.isHolding()).isFalse();
    }
}
