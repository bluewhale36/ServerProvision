package com.example.serverprovision.global.lifecycle;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bmc.entity.BoardBMC;
import com.example.serverprovision.management.bmc.repository.BmcRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.PersistenceExceptionTranslationAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 자원 엔티티의 낙관적 잠금이 실제 DB 에서 겹친 수정을 가리는지 본다. 먼저 읽은 트랜잭션 안에서
 * 다른 트랜잭션이 같은 행을 고쳐 커밋하게 해, 먼저 읽은 쪽의 저장이 충돌로 끝나는지 확인한다.
 */
@DataJpaTest
// 차지하기가 내는 JPA 예외를 Spring 예외로 바꾸는 것은 @Repository 프록시다. 실제 앱에는 기본으로 있고 이 조각에는 없어 들인다.
@ImportAutoConfiguration({JacksonAutoConfiguration.class, PersistenceExceptionTranslationAutoConfiguration.class})
@ActiveProfiles("repo-test")
// 운영 설정과 같은 JDBC 묶음 전송. 차지하기를 UPDATE 로 하면 묶음에 남아 커밋 때 나가는데(HF79 CP5 의 결함), 이 설정이 없으면 그것을 못 잡는다.
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.jdbc.batch_size=20",
        "spring.jpa.properties.hibernate.order_updates=true"})
@Import(LifecycleVersionLock.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LifecycleOptimisticLockJpaTest {

    @Autowired PlatformTransactionManager transactionManager;
    @Autowired EntityManager em;
    @Autowired BiosRepository biosRepository;
    @Autowired BmcRepository bmcRepository;
    @Autowired LifecycleVersionLock versionLock;

    private TransactionTemplate tx;
    private TransactionTemplate otherTx;
    private Long boardId;
    private Long biosId;
    private Long bmcId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        otherTx = new TransactionTemplate(transactionManager);
        otherTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.executeWithoutResult(status -> {
            BoardModel board = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS73-HB1").build();
            em.persist(board);
            BoardBIOS bios = BoardBIOS.builder().boardModel(board).name("MS73-HB1 BIOS").version("F46")
                    .treeRootPath("/opt/fw/bios/F46").entrypointRelativePath("image.RBU")
                    .manifestHash("0".repeat(64)).build();
            em.persist(bios);
            BoardBMC bmc = BoardBMC.builder().boardModel(board).name("MS73-HB1 BMC").version("13.06.19")
                    .treeRootPath("/opt/fw/bmc/13.06.19").legacyFilePath("/opt/fw/bmc/13.06.19")
                    .boardModelIdMirror(board.getId()).entrypointRelativePath("image.bin")
                    .manifestHash("1".repeat(64)).fileCount(1).totalBytes(10L).build();
            em.persist(bmc);
            boardId = board.getId();
            biosId = bios.getId();
            bmcId = bmc.getId();
        });
    }

    @AfterEach
    void cleanUp() {
        tx.executeWithoutResult(status -> {
            em.createNativeQuery("delete from board_bios").executeUpdate();
            em.createNativeQuery("delete from board_bmc").executeUpdate();
            em.createNativeQuery("delete from board_model").executeUpdate();
        });
    }

    private BoardBIOS reloadedBios() {
        return tx.execute(status -> biosRepository.findById(biosId).orElseThrow());
    }

    /** 먼저 읽은 트랜잭션이 {@code staleWork} 를 하기 전에, 다른 트랜잭션이 같은 행을 고쳐 커밋한다. */
    private void readThenOverlapThen(Runnable overlap, java.util.function.Consumer<BoardBIOS> staleWork) {
        tx.executeWithoutResult(status -> {
            BoardBIOS stale = biosRepository.findById(biosId).orElseThrow();
            otherTx.executeWithoutResult(other -> overlap.run());
            staleWork.accept(stale);
        });
    }

    private void deprecateInOtherTransaction() {
        biosRepository.findById(biosId).orElseThrow().deprecate();
    }

    @Test
    @DisplayName("새 행의 잠금 값은 0 이고 고쳐 저장하면 1 이 된다")
    void versionStartsAtZeroAndIncrementsOnUpdate() {
        assertThat(reloadedBios().getLockVersion()).isZero();

        tx.executeWithoutResult(status -> biosRepository.findById(biosId).orElseThrow().deprecate());

        assertThat(reloadedBios().getLockVersion()).isEqualTo(1L);
    }

    @Test
    @DisplayName("먼저 읽은 쪽이 나중에 저장하면 앞의 변경을 덮지 못하고 충돌로 끝난다")
    void staleWriterIsRejectedAndEarlierChangeSurvives() {
        assertThatThrownBy(() -> readThenOverlapThen(this::deprecateInOtherTransaction, BoardBIOS::toggleEnabled))
                .isInstanceOf(OptimisticLockingFailureException.class);

        BoardBIOS saved = reloadedBios();
        assertThat(saved.isDeprecated()).isTrue();
        assertThat(saved.isEnabled()).isTrue();
    }

    @Test
    @DisplayName("BIOS 순위를 한꺼번에 미는 쿼리는 잠금 값도 올려, 먼저 읽어 둔 쪽이 옛 순위를 되쓰지 못한다")
    void biosBulkShiftBumpsVersion() {
        int rankBefore = reloadedBios().getVersionRank();

        assertThatThrownBy(() -> readThenOverlapThen(
                () -> biosRepository.shiftAllVersionRanks(boardId), BoardBIOS::toggleEnabled))
                .isInstanceOf(OptimisticLockingFailureException.class);

        BoardBIOS saved = reloadedBios();
        assertThat(saved.getLockVersion()).isEqualTo(1L);
        assertThat(saved.getVersionRank()).isEqualTo(rankBefore + 1);
    }

    @Test
    @DisplayName("BMC 순위를 한꺼번에 미는 쿼리도 잠금 값을 올린다")
    void bmcBulkShiftBumpsVersion() {
        tx.executeWithoutResult(status -> bmcRepository.shiftAllVersionRanks(boardId));

        BoardBMC saved = tx.execute(status -> bmcRepository.findById(bmcId).orElseThrow());
        assertThat(saved.getLockVersion()).isEqualTo(1L);
    }

    @Test
    @DisplayName("차지하기는 이미 바뀐 행에서 바로 충돌한다. 그 뒤의 코드는 돌지 않는다")
    void claimFailsImmediatelyOnStaleRow() {
        AtomicBoolean reachedAfterClaim = new AtomicBoolean();

        assertThatThrownBy(() -> readThenOverlapThen(this::deprecateInOtherTransaction, stale -> {
            versionLock.claimBeforeFileChange(stale);
            reachedAfterClaim.set(true);
        })).isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(reachedAfterClaim).isFalse();
    }

    @Test
    @DisplayName("겹친 수정이 없으면 차지한 뒤의 변경이 그대로 저장된다. 차지하기는 잠금 값을 올리지 않고 저장이 한 번 올린다")
    void claimThenChangeCommits() {
        tx.executeWithoutResult(status -> {
            BoardBIOS bios = biosRepository.findById(biosId).orElseThrow();
            versionLock.claimBeforeFileChange(bios);
            bios.softDelete();
        });

        BoardBIOS saved = reloadedBios();
        assertThat(saved.isDeleted()).isTrue();
        assertThat(saved.getLockVersion()).isEqualTo(1L);
    }
}
