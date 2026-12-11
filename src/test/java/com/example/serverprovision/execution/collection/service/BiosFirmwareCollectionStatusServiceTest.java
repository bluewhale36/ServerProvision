package com.example.serverprovision.execution.collection.service;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.support.BiosMaterialFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.awaitingReturn;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashing;
import static com.example.serverprovision.support.BiosCollectionFixtures.needsReview;
import static com.example.serverprovision.support.BiosCollectionFixtures.verified;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 펌웨어 칸이 보일 수집의 상태. 버튼의 사유는 시작 가드, 휴지통 이동의 가드와 같은 판정에서 온다. */
class BiosFirmwareCollectionStatusServiceTest {

    private static final List<Long> IDS = List.of(47L, 48L);

    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosCollectionRepository collectionRepository = mock(BiosCollectionRepository.class);
    private final BiosCollectionEligibility eligibility = mock(BiosCollectionEligibility.class);
    private final BiosCollectionGuard guard = mock(BiosCollectionGuard.class);
    private final BiosFirmwareCollectionStatusService service =
            new BiosFirmwareCollectionStatusService(biosRepository, collectionRepository, eligibility, guard);

    private final BoardBIOS bios = firmware(board());
    private final BoardBIOS never = BiosMaterialFixtures.firmware(48L, board(), "F48");
    private final GuestServer named = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID())
            .name("srv-01").build();
    private final GuestServer unnamed = GuestServer.builder().id(UUID.randomUUID())
            .systemUUID(UUID.fromString("aaaaaaaa-0000-4000-8000-0000000000ab")).build();

    @BeforeEach
    void firmwares() {
        given(biosRepository.findAllById(IDS)).willReturn(List.of(bios, never));
        given(collectionRepository.findActiveByBiosIdIn(IDS)).willReturn(List.of());
        given(collectionRepository.findLastClosedByBiosIdIn(IDS)).willReturn(List.of());
    }

    private static BiosCollection withId(BiosCollection collection, long id) {
        ReflectionTestUtils.setField(collection, "id", id);
        return collection;
    }

    @Test
    @DisplayName("수집한 적이 없는 펌웨어도 값이 있다. 보일 수집이 없고 버튼을 막지 않는다")
    void neverCollected() {
        Map<Long, BiosFirmwareCollectionStatusResponse> status = service.statusOf(IDS);

        assertThat(status).containsOnlyKeys(47L, 48L);
        assertThat(status.get(48L).shown()).isNull();
        assertThat(status.get(48L).canStart()).isTrue();
        assertThat(status.get(48L).inUse()).isFalse();
    }

    @Test
    @DisplayName("진행 중: 단계와 서버의 표기를 싣고, 수집 시작과 휴지통 이동을 가드와 같은 문장으로 막는다")
    void running() {
        given(collectionRepository.findActiveByBiosIdIn(IDS)).willReturn(List.of(withId(flashing(named, bios), 3L)));
        given(collectionRepository.findLastClosedByBiosIdIn(IDS)).willReturn(List.of(withId(flashing(named, bios), 3L)));
        given(guard.inUseReason(47L)).willReturn(Optional.of(BiosCollectionGuard.FIRMWARE_IN_USE));
        given(eligibility.firmwarePanelBlock(bios)).willReturn(Optional.of(BiosCollectionGuard.FIRMWARE_IN_USE));

        BiosFirmwareCollectionStatusResponse status = service.statusOf(IDS).get(47L);

        assertThat(status.shown().running()).isTrue();
        assertThat(status.shown().stageLabel()).isEqualTo("굽는 중");
        assertThat(status.shown().serverLabel()).isEqualTo("srv-01");
        assertThat(status.shown().guestServerId()).isEqualTo(named.getId());
        assertThat(status.shown().at()).isEqualTo(T0);
        assertThat(status.inUseReason()).isEqualTo(BiosCollectionGuard.FIRMWARE_IN_USE);
        assertThat(status.startBlockReason()).isEqualTo(BiosCollectionGuard.FIRMWARE_IN_USE);
    }

    @Test
    @DisplayName("예전 수집을 재시도해 진행 중인 것이 가장 최근 것이 아니면 진행 중인 수집을 보인다. 서버의 가드가 보는 것과 같은 기록이다")
    void activeWinsOverLatest() {
        BiosCollection reopened = awaitingReturn(unnamed, bios);
        reopened.fail(BiosCollectionFailure.RETURN_TIMEOUT, null, T0.plusMinutes(25));
        reopened.reopenForRetry(T0.plusMinutes(40));
        BiosCollection newerClosed = verified(named, bios);
        newerClosed.markStored(T0.plusMinutes(30));
        given(collectionRepository.findActiveByBiosIdIn(IDS)).willReturn(List.of(withId(reopened, 3L)));
        given(collectionRepository.findLastClosedByBiosIdIn(IDS)).willReturn(List.of(withId(newerClosed, 4L)));

        BiosFirmwareCollectionStatusResponse.Shown shown = service.statusOf(IDS).get(47L).shown();

        assertThat(shown.running()).isTrue();
        assertThat(shown.guestServerId()).isEqualTo(unnamed.getId());
        // 이름도 사내 시리얼도 없으면 systemUUID 의 끝 묶음을 쓴다
        assertThat(shown.serverLabel()).isEqualTo("0000000000ab");
    }

    @Test
    @DisplayName("같은 시각에 닫힌 수집이 둘이면 나중에 연 것을 보인다. 값이 겹쳐도 화면을 그리다 멈추지 않는다")
    void sameCloseTime_picksLaterOpened() {
        BiosCollection first = verified(named, bios);
        first.markStored(T0.plusMinutes(11));
        BiosCollection second = verified(unnamed, bios);
        second.markStored(T0.plusMinutes(11));
        given(collectionRepository.findLastClosedByBiosIdIn(IDS)).willReturn(List.of(withId(first, 6L), withId(second, 7L)));

        assertThat(service.statusOf(IDS).get(47L).shown().guestServerId()).isEqualTo(unnamed.getId());
    }

    @Test
    @DisplayName("확인 필요: 주의로 보이고 문장과 다음 할 일을 싣는다. 진행 중이 아니므로 버튼을 막지 않는다")
    void needsReviewShown() {
        given(collectionRepository.findLastClosedByBiosIdIn(IDS)).willReturn(List.of(withId(needsReview(named, bios), 5L)));

        BiosFirmwareCollectionStatusResponse status = service.statusOf(IDS).get(47L);

        assertThat(status.shown().needsReview()).isTrue();
        assertThat(status.shown().failed()).isFalse();
        assertThat(status.shown().succeeded()).isFalse();
        assertThat(status.shown().note())
                .isEqualTo("BMC 에서 받은 BIOS 자료를 저장하지 않았습니다. 속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 1개가 있습니다.");
        assertThat(status.shown().nextStep()).isEqualTo("자료를 바꾸려면 최고 관리자가 승인을 취소한 뒤 다시 수집해야 합니다.");
        assertThat(status.shown().at()).isEqualTo(T0.plusMinutes(11));
        assertThat(status.inUse()).isFalse();
        assertThat(status.canStart()).isTrue();
    }

    @Test
    @DisplayName("끝난 수집: 성공은 단계 이름으로, 실패는 그 실패의 문장으로 싣는다. 다음 할 일은 없다")
    void closed() {
        BiosCollection stored = verified(named, bios);
        stored.markStored(T0.plusMinutes(11));
        given(collectionRepository.findLastClosedByBiosIdIn(IDS)).willReturn(List.of(withId(stored, 6L)));
        BiosFirmwareCollectionStatusResponse.Shown shown = service.statusOf(IDS).get(47L).shown();
        assertThat(shown.succeeded()).isTrue();
        assertThat(shown.stageLabel()).isEqualTo("자료 저장 완료");
        assertThat(shown.note()).isNull();
        assertThat(shown.nextStep()).isNull();

        BiosCollection failed = awaitingReturn(named, bios);
        failed.fail(BiosCollectionFailure.RETURN_TIMEOUT, null, T0.plusMinutes(25));
        given(collectionRepository.findLastClosedByBiosIdIn(IDS)).willReturn(List.of(withId(failed, 7L)));
        shown = service.statusOf(IDS).get(47L).shown();
        assertThat(shown.failed()).isTrue();
        assertThat(shown.note()).isEqualTo(BiosCollectionFailure.RETURN_TIMEOUT.getMessage());
    }

    @Test
    @DisplayName("비활성 펌웨어는 수집 시작만 막는다. 휴지통 이동은 막지 않는다")
    void disabledFirmware() {
        given(eligibility.firmwarePanelBlock(bios)).willReturn(Optional.of("비활성인 펌웨어입니다."));

        BiosFirmwareCollectionStatusResponse status = service.statusOf(IDS).get(47L);

        assertThat(status.canStart()).isFalse();
        assertThat(status.startBlockReason()).isEqualTo("비활성인 펌웨어입니다.");
        assertThat(status.inUse()).isFalse();
    }
}
