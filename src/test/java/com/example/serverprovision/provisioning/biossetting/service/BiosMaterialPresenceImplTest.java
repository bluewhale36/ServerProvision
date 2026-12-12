package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 승인 전제가 묻는 두 가지. 자료가 둘 다 있는지와, 있는 자료를 읽을 수 있는지다. */
class BiosMaterialPresenceImplTest {

    private final BiosRegistrySnapshotRepository registryRepository = mock(BiosRegistrySnapshotRepository.class);
    private final BiosSetupDataSnapshotRepository setupDataRepository = mock(BiosSetupDataSnapshotRepository.class);
    private final BiosRegistryResolver registryResolver = mock(BiosRegistryResolver.class);
    private final BiosMaterialPresenceImpl presence =
            new BiosMaterialPresenceImpl(registryRepository, setupDataRepository, registryResolver);

    @Test
    @DisplayName("자료 유무: 속성 JSON 과 메뉴 XML 이 모두 있어야 있다고 답한다")
    void hasBoth() {
        given(registryRepository.existsByBoardBios_Id(1L)).willReturn(true);
        given(setupDataRepository.existsByBoardBios_Id(1L)).willReturn(true);
        given(registryRepository.existsByBoardBios_Id(2L)).willReturn(true);

        assertThat(presence.hasBoth(1L)).isTrue();
        assertThat(presence.hasBoth(2L)).isFalse();
        assertThat(presence.hasBoth(3L)).isFalse();
    }

    @Test
    @DisplayName("읽을 수 있는지: 템플릿의 자격 판정과 같은 판정을 쓴다")
    void areUnreadable() {
        BoardBIOS broken = firmware(1L, board(5L, "MS04-CE0"), "F32");
        BoardBIOS fine = firmware(2L, board(5L, "MS04-CE0"), "F31");
        given(registryResolver.hasUnreadableMaterials(broken)).willReturn(true);

        assertThat(presence.areUnreadable(broken)).isTrue();
        assertThat(presence.areUnreadable(fine)).isFalse();
    }
}
