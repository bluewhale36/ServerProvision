package com.example.serverprovision.maintenance.reconciliation.repository;

import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.maintenance.reconciliation.entity.Drift;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftHandlingAction;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 내용 변경 수용과 BIOS 자료의 앞뒤를 가리는 두 파생 조회가 실제 SQL(H2)로 뜻한 대로 도는지 본다(HF67).
 * 단위 테스트는 저장소를 대역으로 두므로 이름으로 푼 조건(수용만, 가장 늦은 것, 먼저 받은 것)은 여기서만 확인된다.
 */
@DataJpaTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@ActiveProfiles("repo-test")
class ContentAcceptFreshnessJpaTest {

    private static final Instant T0 = Instant.parse("2026-12-24T05:00:00Z");

    @Autowired DriftRepository driftRepository;
    @Autowired BiosRegistrySnapshotRepository registryRepository;
    @Autowired EntityManager em;

    private void closedDrift(ResourceType type, long resourceId, DriftKind kind, Instant resolvedAt, DriftHandlingAction by) {
        Drift drift = Drift.builder().resourceType(type).resourceId(resourceId).kind(kind)
                .oldPath("/fw/x").firstDetectedAt(T0).lastObservedAt(T0).build();
        drift.resolve(resolvedAt, by);
        driftRepository.save(drift);
    }

    private Instant lastAccepted(long biosId) {
        return driftRepository.findFirstByResourceTypeAndResourceIdAndKindAndResolvedByOrderByResolvedAtDesc(
                ResourceType.BIOS_BUNDLE, biosId, DriftKind.HASH_MISMATCH, DriftHandlingAction.ACCEPT_HASH)
                .map(Drift::getResolvedAt).orElse(null);
    }

    @Test
    @DisplayName("마지막 수용: 그 자원의 내용 변경을 수용으로 닫은 것 가운데 가장 늦은 시각이다. 저절로 닫힌 것, 다른 종류, 다른 자원은 세지 않는다")
    void lastAcceptance() {
        closedDrift(ResourceType.BIOS_BUNDLE, 9L, DriftKind.HASH_MISMATCH, T0.plusSeconds(60), DriftHandlingAction.ACCEPT_HASH);
        closedDrift(ResourceType.BIOS_BUNDLE, 9L, DriftKind.HASH_MISMATCH, T0.plusSeconds(600), DriftHandlingAction.ACCEPT_HASH);
        closedDrift(ResourceType.BIOS_BUNDLE, 9L, DriftKind.HASH_MISMATCH, T0.plusSeconds(900), DriftHandlingAction.SCAN_UNOBSERVED);
        closedDrift(ResourceType.BIOS_BUNDLE, 9L, DriftKind.SIGNATURE_INVALID, T0.plusSeconds(1200), DriftHandlingAction.APPLY);
        closedDrift(ResourceType.BMC_FIRMWARE, 9L, DriftKind.HASH_MISMATCH, T0.plusSeconds(1500), DriftHandlingAction.ACCEPT_HASH);
        closedDrift(ResourceType.BIOS_BUNDLE, 3L, DriftKind.HASH_MISMATCH, T0.plusSeconds(1800), DriftHandlingAction.SCAN_UNOBSERVED);
        driftRepository.flush();
        em.clear();

        assertThat(lastAccepted(9L)).isEqualTo(T0.plusSeconds(600));
        assertThat(lastAccepted(3L)).isNull();
    }

    @Test
    @DisplayName("먼저 받은 자료: 받은 때가 견주는 시각보다 앞일 때만 참이다. 같은 시각과 뒤의 시각, 다른 펌웨어의 자료는 거짓이다")
    void materialsCapturedBefore() {
        BoardModel board = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS04-CE0")
                .isEnabled(true).isDeleted(false).build();
        em.persist(board);
        BoardBIOS bios = BoardBIOS.builder().boardModel(board).name("BIOS F29").version("F29")
                .treeRootPath("/srv/bios/f29").entrypointRelativePath("f.nsh")
                .manifestHash("h").markerSignature("s").fileCount(1).totalBytes(10L)
                .versionRank(1).isEnabled(true).isDeleted(false).build();
        em.persist(bios);
        LocalDateTime capturedAt = LocalDateTime.of(2026, 12, 24, 14, 0, 0, 500_000_000);
        registryRepository.saveAndFlush(BiosRegistrySnapshot.uploaded(bios, capturedAt, "root", 1, "{}"));
        em.clear();

        assertThat(registryRepository.existsByBoardBios_IdAndCapturedAtBefore(bios.getId(), capturedAt.plusNanos(1_000))).isTrue();
        assertThat(registryRepository.existsByBoardBios_IdAndCapturedAtBefore(bios.getId(), capturedAt)).isFalse();
        assertThat(registryRepository.existsByBoardBios_IdAndCapturedAtBefore(bios.getId(), capturedAt.minusSeconds(1))).isFalse();
        assertThat(registryRepository.existsByBoardBios_IdAndCapturedAtBefore(bios.getId() + 1, capturedAt.plusDays(1))).isFalse();
    }
}
