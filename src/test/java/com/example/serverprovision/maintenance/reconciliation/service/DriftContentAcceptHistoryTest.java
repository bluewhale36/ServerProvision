package com.example.serverprovision.maintenance.reconciliation.service;

import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.maintenance.reconciliation.entity.Drift;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftHandlingAction;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 내용 변경을 마지막으로 수용한 때(HF67). 수용으로 닫힌 내용 변경 드리프트만 센다. */
class DriftContentAcceptHistoryTest {

    private static final Instant ACCEPTED_AT = Instant.parse("2026-12-24T05:00:00Z");

    private final DriftRepository driftRepository = mock(DriftRepository.class);
    private final DriftContentAcceptHistory history = new DriftContentAcceptHistory(driftRepository);

    @Test
    @DisplayName("그 자원의 내용 변경 가운데 수용으로 닫힌 가장 늦은 것의 닫힌 시각을 답한다")
    void lastAcceptedAt() {
        Drift accepted = mock(Drift.class);
        given(accepted.getResolvedAt()).willReturn(ACCEPTED_AT);
        given(driftRepository.findFirstByResourceTypeAndResourceIdAndKindAndResolvedByOrderByResolvedAtDesc(
                ResourceType.BIOS_BUNDLE, 7L, DriftKind.HASH_MISMATCH, DriftHandlingAction.ACCEPT_HASH))
                .willReturn(Optional.of(accepted));

        assertThat(history.lastAcceptedAt(ResourceType.BIOS_BUNDLE, 7L)).contains(ACCEPTED_AT);
    }

    @Test
    @DisplayName("수용한 적이 없으면 빈 값이다. 다른 자원 종류와 번호는 보지 않는다")
    void emptyWhenNeverAccepted() {
        Drift accepted = mock(Drift.class);
        given(accepted.getResolvedAt()).willReturn(ACCEPTED_AT);
        given(driftRepository.findFirstByResourceTypeAndResourceIdAndKindAndResolvedByOrderByResolvedAtDesc(
                ResourceType.BIOS_BUNDLE, 7L, DriftKind.HASH_MISMATCH, DriftHandlingAction.ACCEPT_HASH))
                .willReturn(Optional.of(accepted));

        assertThat(history.lastAcceptedAt(ResourceType.BIOS_BUNDLE, 8L)).isEmpty();
        assertThat(history.lastAcceptedAt(ResourceType.BMC_FIRMWARE, 7L)).isEmpty();
    }
}
