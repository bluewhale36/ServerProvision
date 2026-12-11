package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.FlashRequestOutcome;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.global.redfish.RedfishTarget;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 수집의 굽기 요청이 굽기 시작 기록의 커밋 뒤에만 나가고 그 결과가 새 트랜잭션으로 적히는지, 그리고 한 서버와 한 펌웨어에
 * 진행 중인 수집이 하나만 저장되는지를 실제 트랜잭션과 실제 DB 로 확인한다. 커밋의 앞뒤와 유일 색인은 mock 으로 볼 수 없다.
 */
@DataJpaTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@ActiveProfiles("repo-test")
@Import({BiosCollectionFlashSender.class, BiosCollectionFlashSettlement.class,
        BiosCollectionAfterCommitJpaTest.Fixtures.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BiosCollectionAfterCommitJpaTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 7, 10, 0);
    private static final String TASK = "/redfish/v1/TaskService/TaskMonitors/14";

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
    @Autowired BiosCollectionRepository collectionRepository;

    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicBoolean startCommittedAtRequest = new AtomicBoolean();
    private TransactionTemplate tx;
    private UUID serverId;
    private Long biosId;
    private Long collectionId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
            em.persist(server);
            BoardModel board = BoardModel.builder()
                    .vendor(com.example.serverprovision.management.board.enums.Vendor.GIGABYTE).modelName("MS73-HB1").build();
            em.persist(board);
            BoardBIOS bios = BoardBIOS.builder().boardModel(board).name("MS73-HB1 BIOS").version("F47")
                    .treeRootPath("/opt/fw/bios/f47").entrypointRelativePath("image.RBU")
                    .manifestHash("0".repeat(64)).build();
            em.persist(bios);
            serverId = server.getId();
            biosId = bios.getId();
        });
    }

    @AfterEach
    void cleanUp() {
        tx.executeWithoutResult(status -> {
            em.createNativeQuery("delete from bios_collection").executeUpdate();
            em.createNativeQuery("delete from guest_server").executeUpdate();
            em.createNativeQuery("delete from board_bios").executeUpdate();
            em.createNativeQuery("delete from board_model").executeUpdate();
        });
    }

    @Test
    @DisplayName("요청은 굽기 시작이 커밋된 뒤에 나간다. 받아들여지면 작업 경로가 그 기록에 남는다")
    void requestLeavesAfterTheStartIsCommitted() {
        answerRequestWith(new FlashRequestOutcome.Accepted(TASK));

        tx.executeWithoutResult(status -> {
            recordFlashStart();
            assertThat(requests).hasValue(0);   // 같은 트랜잭션 안에서는 아직 나가지 않는다
        });

        assertThat(requests).hasValue(1);
        assertThat(startCommittedAtRequest).isTrue();
        BiosCollection saved = collectionRepository.findById(collectionId).orElseThrow();
        assertThat(saved.getStage()).isEqualTo(BiosCollectionStage.FLASHING);
        assertThat(saved.getFlashTaskPath()).isEqualTo(TASK);
    }

    @Test
    @DisplayName("굽기 시작이 커밋되지 못하면 요청이 나가지 않는다")
    void noRequestWhenTheStartIsRolledBack() {
        answerRequestWith(new FlashRequestOutcome.Accepted(TASK));

        tx.executeWithoutResult(status -> {
            recordFlashStart();
            status.setRollbackOnly();
        });

        assertThat(requests).hasValue(0);
        assertThat(collectionRepository.findById(collectionId)).isEmpty();
    }

    @Test
    @DisplayName("요청이 거절되면 전원을 되돌리는 단계가 커밋돼 남는다. 아직 닫히지 않아 서버의 잠금이 유지된다")
    void rejectedRequestIsCommittedAsAborting() {
        answerRequestWith(new FlashRequestOutcome.Refused());

        tx.executeWithoutResult(status -> recordFlashStart());

        BiosCollection saved = collectionRepository.findById(collectionId).orElseThrow();
        assertThat(saved.getStage()).isEqualTo(BiosCollectionStage.ABORTING);
        assertThat(saved.getFailure()).isEqualTo(BiosCollectionFailure.FLASH_REJECTED);
        assertThat(saved.isRunning()).isTrue();
        assertThat(saved.getActiveServerId()).isEqualTo(serverId);
    }

    @Test
    @DisplayName("응답을 받지 못한 요청은 커밋된 굽는 중 그대로 남는다. 전원을 되돌리는 단계로 가지 않는다")
    void unansweredRequestStaysFlashing() {
        answerRequestWith(new FlashRequestOutcome.Unanswered());

        tx.executeWithoutResult(status -> recordFlashStart());

        BiosCollection saved = collectionRepository.findById(collectionId).orElseThrow();
        assertThat(saved.getStage()).isEqualTo(BiosCollectionStage.FLASHING);
        assertThat(saved.getFlashTaskPath()).isNull();
        assertThat(saved.getFailure()).isNull();
        assertThat(saved.getActiveServerId()).isEqualTo(serverId);
        assertThat(requests).hasValue(1);
    }

    @Test
    @DisplayName("요청을 보내다 끊기면 기록은 작업 경로 없이 굽는 중으로 남는다. 요청은 한 번만 나갔다")
    void brokenRequestLeavesTheRecordUnsettled() {
        given(provider.startFlash(any(), any(), any())).willAnswer(call -> {
            requests.incrementAndGet();
            throw new IllegalStateException("요청을 보내다 끊겼다");
        });

        tx.executeWithoutResult(status -> recordFlashStart());

        BiosCollection saved = collectionRepository.findById(collectionId).orElseThrow();
        assertThat(saved.getStage()).isEqualTo(BiosCollectionStage.FLASHING);
        assertThat(saved.getFlashTaskPath()).isNull();
        assertThat(requests).hasValue(1);
    }

    @Test
    @DisplayName("같은 서버에 진행 중인 수집이 있으면 두 번째 저장을 유일 색인이 거절한다. 앞의 것이 닫히면 저장된다")
    void oneRunningCollectionPerServer() {
        Long first = tx.execute(status -> collectionRepository.saveAndFlush(newRequest()).getId());

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> collectionRepository.saveAndFlush(newRequest())))
                .isInstanceOf(DataIntegrityViolationException.class);

        tx.executeWithoutResult(status -> collectionRepository.findById(first).orElseThrow()
                .fail(BiosCollectionFailure.BMC_UNREACHABLE, null, T.plusMinutes(1)));
        Long second = tx.execute(status -> collectionRepository.saveAndFlush(newRequest()).getId());
        assertThat(second).isNotEqualTo(first);
        assertThat(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(serverId).orElseThrow().getId())
                .isEqualTo(second);
    }

    @Test
    @DisplayName("같은 펌웨어로 다른 서버의 수집이 진행 중이면 유일 색인이 거절한다")
    void oneRunningCollectionPerFirmware() {
        tx.executeWithoutResult(status -> collectionRepository.saveAndFlush(newRequest()));
        UUID otherServer = tx.execute(status -> {
            GuestServer other = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
            em.persist(other);
            return other.getId();
        });

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> collectionRepository.saveAndFlush(
                BiosCollection.request(em.find(GuestServer.class, otherServer), em.find(BoardBIOS.class, biosId),
                        "kim.admin", T))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(collectionRepository.findByActiveBiosId(biosId)).isPresent();
    }

    private BiosCollection newRequest() {
        return BiosCollection.request(em.find(GuestServer.class, serverId), em.find(BoardBIOS.class, biosId),
                "kim.admin", T);
    }

    /** 3 행이 하는 일을 그대로 한다. 굽기 시작을 적고 사건을 낸다. */
    private void recordFlashStart() {
        BiosCollection collection = newRequest();
        collection.markPoweredOff(T.plusSeconds(10));
        collection.markFlashStarted(T.plusSeconds(20));
        collectionRepository.saveAndFlush(collection);
        collectionId = collection.getId();
        events.publishEvent(new CollectionFlashStartRecordedEvent(collectionId, serverId, provider,
                new RedfishTarget("10.10.0.51", "BOARD-SERIAL"), Path.of("/opt/fw/bios/f47/image.RBU"), "F47"));
    }

    /** 모의 BMC. 요청을 받는 그때 굽기 시작이 다른 트랜잭션에서 보이는지, 곧 커밋됐는지를 함께 적는다. */
    private void answerRequestWith(FlashRequestOutcome outcome) {
        TransactionTemplate separate = new TransactionTemplate(transactionManager);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        given(provider.startFlash(any(), any(), any())).willAnswer(call -> {
            requests.incrementAndGet();
            startCommittedAtRequest.set(Boolean.TRUE.equals(separate.execute(status ->
                    collectionRepository.findById(collectionId)
                            .map(found -> found.getStage() == BiosCollectionStage.FLASHING).orElse(false))));
            return outcome;
        });
    }
}
