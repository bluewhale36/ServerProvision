package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.marker.ContentAcceptHistory;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** 승인 전제가 묻는 세 가지. 자료가 둘 다 있는지, 지금 내용의 것인지, 있는 자료를 읽을 수 있는지다. */
class BiosMaterialPresenceImplTest {

    private final BiosRegistrySnapshotRepository registryRepository = mock(BiosRegistrySnapshotRepository.class);
    private final BiosSetupDataSnapshotRepository setupDataRepository = mock(BiosSetupDataSnapshotRepository.class);
    private final BiosRegistryResolver registryResolver = mock(BiosRegistryResolver.class);
    private final ContentAcceptHistory acceptHistory = mock(ContentAcceptHistory.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-24T12:00:00Z"), ZoneId.of("Asia/Seoul"));
    private final BiosMaterialPresenceImpl presence =
            new BiosMaterialPresenceImpl(registryRepository, setupDataRepository, registryResolver, acceptHistory, clock);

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

    @Test
    @DisplayName("지금 내용의 것인지: 내용 변경을 수용한 적이 없으면 자료의 받은 때를 묻지 않고 거짓이다")
    void predateAcceptedContent_neverAccepted() {
        given(acceptHistory.lastAcceptedAt(ResourceType.BIOS_BUNDLE, 1L)).willReturn(Optional.empty());

        assertThat(presence.predateAcceptedContent(1L)).isFalse();
        verifyNoInteractions(registryRepository, setupDataRepository);
    }

    @Test
    @DisplayName("지금 내용의 것인지: 두 자료 가운데 하나라도 마지막 수용보다 먼저 받았으면 참이다. 수용 시각은 서버 시간대로 옮겨 견준다")
    void predateAcceptedContent_comparesCapturedAt() {
        // 2026-12-24T05:00:00.700Z 는 서울 14:00:00.7 이다.
        LocalDateTime acceptedAt = LocalDateTime.of(2026, 12, 24, 14, 0, 0, 700_000_000);
        for (long id : new long[]{1L, 2L, 3L}) {
            given(acceptHistory.lastAcceptedAt(ResourceType.BIOS_BUNDLE, id))
                    .willReturn(Optional.of(Instant.parse("2026-12-24T05:00:00.700Z")));
        }
        given(registryRepository.existsByBoardBios_IdAndCapturedAtBefore(1L, acceptedAt)).willReturn(true);
        given(setupDataRepository.existsByBoardBios_IdAndCapturedAtBefore(2L, acceptedAt)).willReturn(true);

        assertThat(presence.predateAcceptedContent(1L)).isTrue();    // 속성 JSON 이 옛 것
        assertThat(presence.predateAcceptedContent(2L)).isTrue();    // 메뉴 XML 이 옛 것
        assertThat(presence.predateAcceptedContent(3L)).isFalse();   // 둘 다 수용 뒤에 받음
    }
}
