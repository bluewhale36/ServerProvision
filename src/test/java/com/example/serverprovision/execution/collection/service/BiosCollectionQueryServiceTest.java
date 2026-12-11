package com.example.serverprovision.execution.collection.service;

import static com.example.serverprovision.support.BiosCollectionFixtures.needsReview;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Sort;
import com.example.serverprovision.execution.collection.exception.BiosCollectionForbiddenException;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionServerPickerResponse;
import com.example.serverprovision.execution.collection.enums.BiosCollectionEntry;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.execution.collection.dto.request.BiosCollectionServerPickerRequest;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionPanelResponse;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.awaitingReturn;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashing;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 서버 상세의 수집 판. 버튼을 둘지, 막힌 사유, 고를 펌웨어, 가장 최근 수집을 등급과 서버 상태에 따라 만든다. */
class BiosCollectionQueryServiceTest {

    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);
    private static final Set<Role> USER = Set.of(Role.USER);

    private final GuestServerRepository guestServerRepository = mock(GuestServerRepository.class);
    private final BiosCollectionRepository collectionRepository = mock(BiosCollectionRepository.class);
    private final BiosCollectionEligibility eligibility = mock(BiosCollectionEligibility.class);
    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosCollectionQueryService service =
            new BiosCollectionQueryService(guestServerRepository, collectionRepository, eligibility, biosRepository);

    private final GuestServer server = server();
    private final BoardBIOS bios = firmware(board());

    @BeforeEach
    void offeredServer() {
        given(guestServerRepository.findById(server.getId())).willReturn(Optional.of(server));
        given(eligibility.offeredOn(server)).willReturn(true);
        given(eligibility.candidatesFor(server)).willReturn(List.of(bios));
        given(eligibility.serverBlocks(server)).willReturn(List.of());
        given(eligibility.firmwareBlock(server, bios, BiosCollectionEntry.SERVER_OVERVIEW)).willReturn(Optional.empty());
        given(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(server.getId())).willReturn(Optional.empty());
    }

    @Test
    @DisplayName("관리자와 준비된 서버: 버튼을 두고 막지 않는다. 후보가 고를 수 있는 상태로 실린다")
    void startable() {
        BiosCollectionPanelResponse panel = service.panelOf(server.getId(), ADMIN);

        assertThat(panel.offered()).isTrue();
        assertThat(panel.startable()).isTrue();
        assertThat(panel.candidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.id()).isEqualTo(47L);
            assertThat(candidate.version()).isEqualTo("F47");
            assertThat(candidate.selectable()).isTrue();
        });
        assertThat(panel.current()).isNull();
        assertThat(panel.running()).isFalse();
        assertThat(panel.powerAndRecallBlockReason()).isNull();
    }

    @Test
    @DisplayName("사용자 등급에게는 버튼을 두지 않는다. 후보와 사유도 만들지 않는다")
    void userGradeHasNoButton() {
        BiosCollectionPanelResponse panel = service.panelOf(server.getId(), USER);

        assertThat(panel.offered()).isFalse();
        assertThat(panel.startable()).isFalse();
        assertThat(panel.candidates()).isEmpty();
        verify(eligibility, never()).candidatesFor(any());
        verify(eligibility, never()).serverBlocks(any());
    }

    @Test
    @DisplayName("미승인 펌웨어가 등록되지 않은 메인보드의 서버, 개시했거나 회수된 서버에는 버튼을 두지 않는다")
    void noCandidateOrNotOffered() {
        given(eligibility.candidatesFor(server)).willReturn(List.of());
        assertThat(service.panelOf(server.getId(), ADMIN).offered()).isFalse();

        given(eligibility.candidatesFor(server)).willReturn(List.of(bios));
        given(eligibility.offeredOn(server)).willReturn(false);
        assertThat(service.panelOf(server.getId(), ADMIN).offered()).isFalse();
    }

    @Test
    @DisplayName("서버의 사유가 있으면 버튼은 두되 막고, 사유를 한 문장으로 잇는다")
    void blockedByServer() {
        given(eligibility.serverBlocks(server)).willReturn(List.of("진단 수집이 끝나지 않았습니다.", "BMC 주소가 수집되지 않았습니다."));

        BiosCollectionPanelResponse panel = service.panelOf(server.getId(), ADMIN);

        assertThat(panel.offered()).isTrue();
        assertThat(panel.startable()).isFalse();
        assertThat(panel.blockSentence()).isEqualTo("진단 수집이 끝나지 않았습니다. BMC 주소가 수집되지 않았습니다.");
    }

    @Test
    @DisplayName("고를 수 있는 펌웨어가 없으면 버튼을 막고 그 사실을 말한다. 펌웨어마다의 사유는 고르기 창에 실린다")
    void noSelectableFirmware() {
        given(eligibility.firmwareBlock(server, bios, BiosCollectionEntry.SERVER_OVERVIEW)).willReturn(Optional.of("비활성인 펌웨어입니다."));

        BiosCollectionPanelResponse panel = service.panelOf(server.getId(), ADMIN);

        assertThat(panel.startable()).isFalse();
        assertThat(panel.blockSentence()).isEqualTo("수집할 수 있는 펌웨어가 없습니다.");
        assertThat(panel.candidates().getFirst().blockReason()).isEqualTo("비활성인 펌웨어입니다.");
    }

    @Test
    @DisplayName("진행 중인 수집: 단계와 펌웨어를 싣고, 전원 조작과 회수를 막는 사유를 가드와 같은 문장으로 낸다")
    void running() {
        given(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(server.getId()))
                .willReturn(Optional.of(flashing(server, bios)));

        BiosCollectionPanelResponse panel = service.panelOf(server.getId(), USER);

        assertThat(panel.running()).isTrue();
        assertThat(panel.current().stageLabel()).isEqualTo("굽는 중");
        assertThat(panel.current().targetVersion()).isEqualTo("F47");
        assertThat(panel.current().requestedBy()).isEqualTo("kim.admin");
        assertThat(panel.powerAndRecallBlockReason()).isEqualTo(ServerCollectionBlock.IN_PROGRESS.getMessage());
        assertThat(panel.lockedReason()).isNull();
    }

    @Test
    @DisplayName("잠긴 실패: 실패 문장과 잠금의 사유를 싣는다. 전원 조작과 회수는 막지 않고 재시도도 두지 않는다")
    void lockedFailure() {
        BiosCollection failed = flashing(server, bios);
        failed.fail(BiosCollectionFailure.FLASH_UNSETTLED, null, T0.plusMinutes(16));
        given(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(server.getId())).willReturn(Optional.of(failed));

        BiosCollectionPanelResponse panel = service.panelOf(server.getId(), ADMIN);

        assertThat(panel.lockedByFailure()).isTrue();
        assertThat(panel.current().closedSentence()).startsWith("굽기 요청이 BMC 에 전달됐는지 확인하지 못했습니다.")
                .contains("BMC 에서 굽기가 끝났는지 먼저 확인해야 합니다.");
        assertThat(panel.lockedReason()).isEqualTo(ServerCollectionBlock.LOCKED_BY_FAILURE.getMessage());
        assertThat(panel.powerAndRecallBlockReason()).isNull();
        assertThat(panel.retryOffered()).isFalse();
    }

    @Test
    @DisplayName("재시도할 수 있는 실패: 관리자에게는 재시도를 두고 사용자 등급에게는 두지 않는다")
    void retryOfferedToCollectorsOnly() {
        BiosCollection failed = awaitingReturn(server, bios);
        failed.fail(BiosCollectionFailure.RETURN_TIMEOUT, null, T0.plusMinutes(25));
        given(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(server.getId())).willReturn(Optional.of(failed));

        assertThat(service.panelOf(server.getId(), ADMIN).retryOffered()).isTrue();
        assertThat(service.panelOf(server.getId(), USER).retryOffered()).isFalse();
    }

    @Test
    @DisplayName("'확인 필요': 성공도 실패도 잠금도 아니다. 문장과 차이의 요약, 다음 할 일을 싣고 관리자에게 재시도를 둔다")
    void needsReviewPanel() {
        given(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(server.getId()))
                .willReturn(Optional.of(needsReview(server, bios)));

        BiosCollectionPanelResponse panel = service.panelOf(server.getId(), ADMIN);

        assertThat(panel.current().needsReview()).isTrue();
        assertThat(panel.current().succeeded()).isFalse();
        assertThat(panel.current().failed()).isFalse();
        assertThat(panel.current().running()).isFalse();
        assertThat(panel.lockedByFailure()).isFalse();
        assertThat(panel.current().closedSentence())
                .isEqualTo("BMC 에서 받은 BIOS 자료를 저장하지 않았습니다. 속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 1개가 있습니다.");
        assertThat(panel.current().nextStep()).isEqualTo("자료를 바꾸려면 최고 관리자가 승인을 취소한 뒤 다시 수집해야 합니다.");
        assertThat(panel.retryOffered()).isTrue();
        assertThat(service.panelOf(server.getId(), USER).retryOffered()).isFalse();
    }

    @Test
    @DisplayName("수집 행은 그 펌웨어의 칸으로 가는 메인보드와 펌웨어의 id 를 싣는다")
    void firmwareLink() {
        given(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(server.getId()))
                .willReturn(Optional.of(flashing(server, bios)));

        assertThat(service.panelOf(server.getId(), ADMIN).current().firmwareLink())
                .isEqualTo(new BiosCollectionPanelResponse.FirmwareLink(5L, 47L));
    }

    @Test
    @DisplayName("서버 고르기 창: 그 메인보드의 개시 전 서버를 싣고, 막힌 서버는 서버 가드의 첫 사유와 함께 싣는다")
    void serverPicker() {
        GuestServer blocked = server();
        given(biosRepository.findByIdAndBoardModel_Id(47L, 5L)).willReturn(Optional.of(bios));
        given(eligibility.firmwareOwnBlock(bios, BiosCollectionEntry.FIRMWARE_PANEL)).willReturn(Optional.empty());
        given(guestServerRepository.findAll(org.mockito.ArgumentMatchers.<Specification<GuestServer>>any(), any(Sort.class)))
                .willReturn(List.of(server, blocked));
        given(eligibility.firstServerBlock(server)).willReturn(Optional.empty());
        given(eligibility.firstServerBlock(blocked)).willReturn(Optional.of("진단 수집이 끝나지 않았습니다."));
        given(guestServerRepository.count(org.mockito.ArgumentMatchers.<Specification<GuestServer>>any())).willReturn(7L);

        BiosCollectionServerPickerResponse picker = service.serverPickerOf(5L, 47L, BiosCollectionServerPickerRequest.none(), ADMIN);

        assertThat(picker.firmwareBlocked()).isFalse();
        // 조건을 걸기 전의 후보 수는 따로 센다. 조건에 맞는 줄의 수와 다를 수 있다
        assertThat(picker.candidateCount()).isEqualTo(7L);
        assertThat(picker.hasCandidates()).isTrue();
        assertThat(picker.approved()).isFalse();
        assertThat(picker.servers()).extracting(BiosCollectionServerPickerResponse.ServerRow::id)
                .containsExactly(server.getId(), blocked.getId());
        assertThat(picker.servers().get(0).selectable()).isTrue();
        assertThat(picker.servers().get(1).selectable()).isFalse();
        assertThat(picker.servers().get(1).blockReason()).isEqualTo("진단 수집이 끝나지 않았습니다.");
        assertThat(picker.servers().get(0).systemUuid()).isEqualTo(server.getSystemUUID().toString());
    }

    @Test
    @DisplayName("서버 고르기 창: 고를 수 있는 서버를 먼저 싣는다. 막힌 서버가 위에 쌓여 고를 서버가 화면 밖으로 밀리지 않게 한다")
    void serverPicker_selectableFirst() {
        GuestServer blockedNewest = server();
        GuestServer blockedOlder = server();
        given(biosRepository.findByIdAndBoardModel_Id(47L, 5L)).willReturn(Optional.of(bios));
        given(eligibility.firmwareOwnBlock(bios, BiosCollectionEntry.FIRMWARE_PANEL)).willReturn(Optional.empty());
        given(guestServerRepository.findAll(org.mockito.ArgumentMatchers.<Specification<GuestServer>>any(), any(Sort.class)))
                .willReturn(List.of(blockedNewest, server, blockedOlder));
        given(eligibility.firstServerBlock(server)).willReturn(Optional.empty());
        given(eligibility.firstServerBlock(blockedNewest)).willReturn(Optional.of("진단 수집이 끝나지 않았습니다."));
        given(eligibility.firstServerBlock(blockedOlder)).willReturn(Optional.of("BMC 주소가 수집되지 않았습니다."));

        assertThat(service.serverPickerOf(5L, 47L, BiosCollectionServerPickerRequest.none(), ADMIN).servers())
                .extracting(BiosCollectionServerPickerResponse.ServerRow::id)
                .containsExactly(server.getId(), blockedNewest.getId(), blockedOlder.getId());
    }

    @Test
    @DisplayName("서버 고르기 창: '수집 가능한 것만' 이면 막힌 서버를 줄에서 뺀다. 조건 전의 후보 수는 그대로다")
    void serverPicker_selectableOnly() {
        GuestServer blocked = server();
        given(biosRepository.findByIdAndBoardModel_Id(47L, 5L)).willReturn(Optional.of(bios));
        given(eligibility.firmwareOwnBlock(bios, BiosCollectionEntry.FIRMWARE_PANEL)).willReturn(Optional.empty());
        given(guestServerRepository.findAll(org.mockito.ArgumentMatchers.<Specification<GuestServer>>any(), any(Sort.class)))
                .willReturn(List.of(blocked, server));
        given(guestServerRepository.count(org.mockito.ArgumentMatchers.<Specification<GuestServer>>any())).willReturn(2L);
        given(eligibility.firstServerBlock(server)).willReturn(Optional.empty());
        given(eligibility.firstServerBlock(blocked)).willReturn(Optional.of("진단 수집이 끝나지 않았습니다."));

        BiosCollectionServerPickerResponse picker = service.serverPickerOf(5L, 47L,
                new BiosCollectionServerPickerRequest(null, null, null, true), ADMIN);

        assertThat(picker.servers()).extracting(BiosCollectionServerPickerResponse.ServerRow::id).containsExactly(server.getId());
        assertThat(picker.candidateCount()).isEqualTo(2L);
    }

    @Test
    @DisplayName("서버 고르기 창: 그 메인보드에 개시 전 서버가 없으면 후보 수가 0 이다")
    void serverPicker_noCandidates() {
        given(biosRepository.findByIdAndBoardModel_Id(47L, 5L)).willReturn(Optional.of(bios));
        given(eligibility.firmwareOwnBlock(bios, BiosCollectionEntry.FIRMWARE_PANEL)).willReturn(Optional.empty());
        given(guestServerRepository.findAll(org.mockito.ArgumentMatchers.<Specification<GuestServer>>any(), any(Sort.class)))
                .willReturn(List.of());

        BiosCollectionServerPickerResponse picker = service.serverPickerOf(5L, 47L, BiosCollectionServerPickerRequest.none(), ADMIN);

        assertThat(picker.hasCandidates()).isFalse();
        assertThat(picker.servers()).isEmpty();
    }

    @Test
    @DisplayName("서버 고르기 창: 펌웨어가 수집할 수 없는 상태면 서버를 찾지 않고 그 사유만 싣는다")
    void serverPicker_firmwareBlocked() {
        given(biosRepository.findByIdAndBoardModel_Id(47L, 5L)).willReturn(Optional.of(bios));
        given(eligibility.firmwareOwnBlock(bios, BiosCollectionEntry.FIRMWARE_PANEL))
                .willReturn(Optional.of("펌웨어 파일을 사용할 수 없습니다."));

        BiosCollectionServerPickerResponse picker = service.serverPickerOf(5L, 47L, BiosCollectionServerPickerRequest.none(), ADMIN);

        assertThat(picker.firmwareBlocked()).isTrue();
        assertThat(picker.firmwareBlockReason()).isEqualTo("펌웨어 파일을 사용할 수 없습니다.");
        assertThat(picker.servers()).isEmpty();
        verify(guestServerRepository, never())
                .findAll(org.mockito.ArgumentMatchers.<Specification<GuestServer>>any(), any(Sort.class));
    }

    @Test
    @DisplayName("서버 고르기 창: 사용자 등급은 403, 메인보드와 펌웨어가 짝이 아니면 404 다")
    void serverPicker_forbiddenAndNotFound() {
        assertThatThrownBy(() -> service.serverPickerOf(5L, 47L, BiosCollectionServerPickerRequest.none(), USER))
                .isInstanceOf(BiosCollectionForbiddenException.class);

        given(biosRepository.findByIdAndBoardModel_Id(47L, 9L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.serverPickerOf(9L, 47L, BiosCollectionServerPickerRequest.none(), ADMIN)).isInstanceOf(BiosNotFoundException.class);
    }

    @Test
    @DisplayName("없는 서버는 404 다")
    void serverNotFound() {
        UUID missing = UUID.randomUUID();
        given(guestServerRepository.findById(missing)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.panelOf(missing, ADMIN)).isInstanceOf(GuestServerNotFoundException.class);
    }
}
