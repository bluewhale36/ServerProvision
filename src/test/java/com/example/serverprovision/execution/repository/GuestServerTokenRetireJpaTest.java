package com.example.serverprovision.execution.repository;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.vo.GuestToken;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HF57 — 없앤 게스트 토큰이 실제 SQL 에서도 찾아지지 않는지 본다. 인증은 이 조회 하나로 게스트를 찾으므로,
 * 조회가 비면 그 토큰의 요청은 401 이 된다.
 */
@DataJpaTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@ActiveProfiles("repo-test")
class GuestServerTokenRetireJpaTest {

    @Autowired GuestServerRepository repository;
    @Autowired EntityManager em;

    private GuestServer persisted() {
        GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        server.issueTokenIfAbsent();
        em.persist(server);
        em.flush();
        return server;
    }

    @Test
    @DisplayName("없애기 전에는 토큰으로 서버를 찾고, 없앤 뒤에는 같은 토큰으로 찾지 못한다")
    void retiredTokenIsNotFound() {
        GuestServer server = persisted();
        GuestToken token = server.getGuestToken();
        assertThat(repository.findByGuestToken(token)).contains(server);

        server.retireToken();
        em.flush();
        em.clear();

        assertThat(repository.findByGuestToken(token)).isEmpty();
        assertThat(repository.findById(server.getId()).orElseThrow().getGuestToken()).isNull();
    }

    @Test
    @DisplayName("회수하면 토큰이 함께 없어지고, 토큰 없는 서버가 여럿이어도 유일 제약에 걸리지 않는다")
    void decommissionRetires_andManyTokenlessRowsCoexist() {
        GuestServer first = persisted();
        GuestServer second = persisted();
        GuestToken firstToken = first.getGuestToken();

        first.decommission(LocalDateTime.of(2026, 12, 21, 1, 0));
        second.decommission(LocalDateTime.of(2026, 12, 21, 1, 0));
        em.flush();
        em.clear();

        assertThat(repository.findByGuestToken(firstToken)).isEmpty();
        assertThat(repository.findById(first.getId()).orElseThrow().getGuestToken()).isNull();
        assertThat(repository.findById(second.getId()).orElseThrow().getGuestToken()).isNull();
    }

    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Test
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("토큰을 없애기 전에 서버를 읽어 둔 다른 트랜잭션이 나중에 커밋해도 없앤 토큰과 회수 시각이 되살아나지 않는다")
    void staleWriterDoesNotRestoreRetiredToken() {
        UUID id = UUID.randomUUID();
        EntityManager stale = entityManagerFactory.createEntityManager();
        EntityManager retiring = entityManagerFactory.createEntityManager();
        try {
            stale.getTransaction().begin();
            GuestServer seeded = GuestServer.builder().id(id).systemUUID(UUID.randomUUID()).build();
            seeded.issueTokenIfAbsent();
            stale.persist(seeded);
            stale.getTransaction().commit();
            stale.clear();

            stale.getTransaction().begin();
            GuestServer readBeforeRetire = stale.find(GuestServer.class, id);   // 토큰이 있는 상태로 읽어 둔다
            GuestToken token = readBeforeRetire.getGuestToken();

            retiring.getTransaction().begin();
            retiring.find(GuestServer.class, id).decommission(LocalDateTime.of(2026, 12, 21, 1, 0));
            retiring.getTransaction().commit();

            readBeforeRetire.touchBoot(LocalDateTime.of(2026, 12, 21, 1, 1));   // 다른 열만 바꾸고 뒤늦게 커밋한다
            stale.getTransaction().commit();
            stale.clear();

            GuestServer after = stale.find(GuestServer.class, id);
            assertThat(after.getGuestToken()).isNull();
            assertThat(after.isDecommissioned()).isTrue();
            assertThat(after.getLastBootAt()).isEqualTo(LocalDateTime.of(2026, 12, 21, 1, 1));
            assertThat(repository.findByGuestToken(token)).isEmpty();
        } finally {
            if (stale.getTransaction().isActive()) stale.getTransaction().rollback();
            if (retiring.getTransaction().isActive()) retiring.getTransaction().rollback();
            stale.getTransaction().begin();
            GuestServer leftover = stale.find(GuestServer.class, id);
            if (leftover != null) stale.remove(leftover);
            stale.getTransaction().commit();
            stale.close();
            retiring.close();
        }
    }
}
