package com.example.serverprovision.maintenance.reconciliation.service;

import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.maintenance.reconciliation.entity.Drift;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftStatus;
import com.example.serverprovision.maintenance.reconciliation.repository.DriftRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 닫히지 않은 내용 변경 드리프트가 있는지(HF67). 해결된 것만 빼므로 보관 중인 것도 닫히지 않은 것으로 센다. */
class DriftContentChangeProbeTest {

    private final DriftRepository driftRepository = mock(DriftRepository.class);
    private final DriftContentChangeProbe probe = new DriftContentChangeProbe(driftRepository);

    @Test
    @DisplayName("그 자원의 내용 변경 가운데 해결되지 않은 것이 있으면 참이다(열린 것과 보관 중)")
    void changedWhenUnresolvedDriftExists() {
        given(driftRepository.findFirstByResourceTypeAndResourceIdAndKindAndStatusNot(
                ResourceType.BIOS_BUNDLE, 7L, DriftKind.HASH_MISMATCH, DriftStatus.RESOLVED))
                .willReturn(Optional.of(mock(Drift.class)));

        assertThat(probe.isContentChanged(ResourceType.BIOS_BUNDLE, 7L)).isTrue();
    }

    @Test
    @DisplayName("해결됐거나 없으면 거짓이다. 다른 자원 종류와 번호는 보지 않는다")
    void notChangedOtherwise() {
        given(driftRepository.findFirstByResourceTypeAndResourceIdAndKindAndStatusNot(
                ResourceType.BIOS_BUNDLE, 7L, DriftKind.HASH_MISMATCH, DriftStatus.RESOLVED))
                .willReturn(Optional.of(mock(Drift.class)));

        assertThat(probe.isContentChanged(ResourceType.BMC_FIRMWARE, 7L)).isFalse();
        assertThat(probe.isContentChanged(ResourceType.BIOS_BUNDLE, 8L)).isFalse();
    }
}
