package com.example.serverprovision.execution.collection.service;

import com.example.serverprovision.execution.collection.enums.BiosCollectionEntry;
import com.example.serverprovision.execution.collection.spi.BiosCollectionImagePort;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.DiscoveryStage;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.StartNetworkPolicy;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.execution.vo.StartNetworkBlock;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.support.BiosMaterialFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 수집의 시작 조건. 서버와 펌웨어의 사유가 화면의 비활성 사유와 서버의 가드에 함께 쓰인다. */
class BiosCollectionEligibilityTest {

    private final ProvisioningProgressRepository progressRepository = mock(ProvisioningProgressRepository.class);
    private final GuestServerDetailRepository detailRepository = mock(GuestServerDetailRepository.class);
    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final StartNetworkPolicy networkPolicy = mock(StartNetworkPolicy.class);
    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final BiosCollectionImagePort imagePort = mock(BiosCollectionImagePort.class);
    private final BiosCollectionGuard guard = mock(BiosCollectionGuard.class);
    private final BiosCollectionEligibility eligibility = new BiosCollectionEligibility(progressRepository,
            detailRepository, biosRepository, networkPolicy, List.of(provider), imagePort, guard);

    private final BoardModel board = board();
    private final BoardBIOS bios = firmware(board);
    private GuestServer server;
    private ProvisioningProgress progress;

    @BeforeEach
    void readyServer() {
        server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        progress = ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server)
                .currentStep(ProvisioningPhaseStep.INFORMATION_PERSISTING).lastTransitionAt(T0).build();
        given(progressRepository.findByGuestServer_Id(server.getId())).willReturn(Optional.of(progress));
        detailIs(diagnosed(IpAddressVO.of("10.10.0.51")));
        given(provider.supports(any(), any())).willReturn(true);
        given(networkPolicy.blocksOf(server.getId())).willReturn(List.of());
        given(guard.assignAndStartBlockReason(server.getId())).willReturn(Optional.empty());
        given(guard.inUseReason(anyLong())).willReturn(Optional.empty());
        given(imagePort.resolve(anyLong(), anyLong()))
                .willReturn(AxisResolution.selected(47L, "MS73-HB1 BIOS", "F47", "/opt/fw/bios/image.RBU"));
    }

    private GuestServerDetail diagnosed(IpAddressVO bmcIp) {
        return GuestServerDetail.builder().id(UUID.randomUUID()).guestServer(server).boardModel(board)
                .boardSerial("BOARD-SERIAL").discoveryStage(DiscoveryStage.DIAGNOSTIC_ENRICHED).bmcIp(bmcIp).build();
    }

    private void detailIs(GuestServerDetail detail) {
        given(detailRepository.findByServerIdWithBoardModel(server.getId())).willReturn(Optional.ofNullable(detail));
    }

    @Test
    @DisplayName("진단을 마친 개시 전 서버는 막는 사유가 없다")
    void ready() {
        assertThat(eligibility.offeredOn(server)).isTrue();
        assertThat(eligibility.serverBlocks(server)).isEmpty();
        assertThat(eligibility.firmwareBlock(server, bios, BiosCollectionEntry.SERVER_OVERVIEW)).isEmpty();
    }

    @Test
    @DisplayName("회수된 서버와 개시한 서버에는 버튼을 두지 않는다. 가드는 그 사유 하나로 거절한다")
    void notOffered() {
        progress.start(T0);
        assertThat(eligibility.offeredOn(server)).isFalse();
        assertThat(eligibility.serverBlocks(server))
                .containsExactly("프로비저닝을 개시한 서버에서는 BIOS 자료 수집을 할 수 없습니다.");

        GuestServer recalled = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID())
                .decommissionedAt(LocalDateTime.of(2026, 12, 1, 9, 0)).build();
        assertThat(eligibility.offeredOn(recalled)).isFalse();
        assertThat(eligibility.serverBlocks(recalled))
                .containsExactly("회수된 서버에서는 BIOS 자료 수집을 할 수 없습니다.");
    }

    @Test
    @DisplayName("진행 기록이 없는 서버는 개시한 서버와 같이 다룬다")
    void missingProgress() {
        given(progressRepository.findByGuestServer_Id(server.getId())).willReturn(Optional.empty());

        assertThat(eligibility.offeredOn(server)).isFalse();
    }

    @Test
    @DisplayName("진단이 끝나지 않았으면 그 사유를 낸다. BMC 주소와 제공자는 그 뒤에 본다")
    void notDiagnosed() {
        detailIs(null);
        assertThat(eligibility.serverBlocks(server)).containsExactly("진단 수집이 끝나지 않았습니다.");

        detailIs(GuestServerDetail.builder().id(UUID.randomUUID()).guestServer(server).boardModel(board)
                .discoveryStage(DiscoveryStage.IPXE_REGISTERED).build());
        assertThat(eligibility.serverBlocks(server)).containsExactly("진단 수집이 끝나지 않았습니다.");
    }

    @Test
    @DisplayName("BMC 주소가 없거나 제공자가 지원하지 않으면 그 사유를 낸다")
    void bmcMissingOrUnsupported() {
        detailIs(diagnosed(null));
        assertThat(eligibility.serverBlocks(server)).containsExactly("BMC 주소가 수집되지 않았습니다.");

        detailIs(diagnosed(IpAddressVO.of("10.10.0.51")));
        given(provider.supports(any(), any())).willReturn(false);
        assertThat(eligibility.serverBlocks(server)).containsExactly("이 서버의 BMC 로는 펌웨어를 원격으로 구울 수 없습니다.");
    }

    @Test
    @DisplayName("실패 상태, 허용 대역, 수집의 잠금은 함께 걸리면 모두 낸다")
    void severalReasons() {
        progress.markFailed(T0);
        StartNetworkBlock network = mock(StartNetworkBlock.class);
        given(network.message()).willReturn("BMC 주소가 허용 대역 밖입니다.");
        given(networkPolicy.blocksOf(server.getId())).willReturn(List.of(network));
        given(guard.assignAndStartBlockReason(server.getId()))
                .willReturn(Optional.of(ServerCollectionBlock.LOCKED_BY_FAILURE.getMessage()));

        assertThat(eligibility.serverBlocks(server)).containsExactly(
                "실패 상태의 서버에서는 BIOS 자료 수집을 할 수 없습니다.",
                "BMC 주소가 허용 대역 밖입니다.",
                "BIOS 자료 수집이 실패한 서버입니다. 서버를 회수한 뒤 다시 등록해야 합니다.");
    }

    @Test
    @DisplayName("후보: 그 메인보드의 휴지통이 아닌 펌웨어 가운데 미승인만 고른다")
    void candidates() {
        BoardBIOS approved = BiosMaterialFixtures.approvedFirmware(46L, board, "F46");
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(board.getId()))
                .willReturn(List.of(bios, approved));

        assertThat(eligibility.candidatesFor(server)).containsExactly(bios);
    }

    @Test
    @DisplayName("펌웨어의 사유 순서: 다른 메인보드, 휴지통, 비활성, 승인, 파일, 쓰이는 중")
    void firmwareBlockOrder() {
        BoardModel other = BiosMaterialFixtures.board(9L, "MD72-HB3");
        assertThat(eligibility.firmwareBlock(server, firmware(other), BiosCollectionEntry.SERVER_OVERVIEW))
                .contains("이 서버의 메인보드에 등록된 펌웨어가 아닙니다.");
        assertThat(eligibility.firmwareBlock(server, withState(false, true), BiosCollectionEntry.SERVER_OVERVIEW)).contains("휴지통에 있는 펌웨어입니다.");
        assertThat(eligibility.firmwareBlock(server, withState(false, false), BiosCollectionEntry.SERVER_OVERVIEW)).contains("비활성인 펌웨어입니다.");
        assertThat(eligibility.firmwareBlock(server, BiosMaterialFixtures.approvedFirmware(46L, board, "F46"), BiosCollectionEntry.SERVER_OVERVIEW))
                .contains("승인된 펌웨어로는 서버 개요에서 BIOS 자료를 수집할 수 없습니다.");
        // 여기까지는 파일을 보지 않는다.
        verify(imagePort, never()).resolve(anyLong(), anyLong());

        given(imagePort.resolve(47L, board.getId())).willReturn(AxisResolution.of(FirmwareAxisReason.FILE_MISSING));
        assertThat(eligibility.firmwareBlock(server, bios, BiosCollectionEntry.SERVER_OVERVIEW))
                .contains("펌웨어 파일을 사용할 수 없습니다. BIOS 파일 관리에서 파일과 무결성 표식을 확인해야 합니다.");

        // 내용 변경 표시가 열린 펌웨어는 갈 곳이 다르다. 개시를 막는 문장과 같은 문장으로 말한다.
        given(imagePort.resolve(47L, board.getId())).willReturn(AxisResolution.of(FirmwareAxisReason.CONTENT_CHANGED));
        assertThat(eligibility.firmwareBlock(server, bios, BiosCollectionEntry.SERVER_OVERVIEW))
                .contains("BIOS 펌웨어 파일의 내용이 등록한 때와 달라 자원 무결성 점검에서 내용 변경을 해결해야 합니다.");
    }

    @Test
    @DisplayName("쓰이는 중인 펌웨어는 시작을 막지만, 펌웨어 자신의 상태를 묻는 판정에는 걸리지 않는다")
    void inUseBlocksOnlyTheStart() {
        given(guard.inUseReason(47L)).willReturn(Optional.of(BiosCollectionGuard.FIRMWARE_IN_USE));

        assertThat(eligibility.firmwareBlock(server, bios, BiosCollectionEntry.SERVER_OVERVIEW)).contains(BiosCollectionGuard.FIRMWARE_IN_USE);
        assertThat(eligibility.firmwareUsabilityBlock(server, bios)).isEmpty();
    }

    @Test
    @DisplayName("승인된 펌웨어는 서버 개요에서는 막고 펌웨어 칸에서는 연다. 나머지 사유는 두 자리에서 같다")
    void approvedFirmware_dependsOnEntry() {
        BoardBIOS approved = BiosMaterialFixtures.approvedFirmware(46L, board, "F46");
        given(imagePort.resolve(46L, board.getId()))
                .willReturn(AxisResolution.selected(46L, "BIOS", "MS73-HB1", "F46", "/fw/F46.bin"));

        assertThat(eligibility.firmwareBlock(server, approved, BiosCollectionEntry.SERVER_OVERVIEW))
                .contains("승인된 펌웨어로는 서버 개요에서 BIOS 자료를 수집할 수 없습니다.");
        assertThat(eligibility.firmwareBlock(server, approved, BiosCollectionEntry.FIRMWARE_PANEL)).isEmpty();
        assertThat(eligibility.firmwareOwnBlock(approved, BiosCollectionEntry.FIRMWARE_PANEL)).isEmpty();
        // 굽기 직전의 재확인은 승인 여부를 보지 않는다.
        assertThat(eligibility.firmwareUsabilityBlock(server, approved)).isEmpty();

        assertThat(eligibility.firmwareBlock(server, withState(false, false), BiosCollectionEntry.FIRMWARE_PANEL))
                .contains("비활성인 펌웨어입니다.");
        assertThat(eligibility.firmwareBlock(server, firmware(BiosMaterialFixtures.board(9L, "MD72-HB3")),
                BiosCollectionEntry.FIRMWARE_PANEL)).contains("이 서버의 메인보드에 등록된 펌웨어가 아닙니다.");
    }

    @Test
    @DisplayName("펌웨어 칸의 버튼이 보는 판정은 파일을 열지 않는다. 비활성과 쓰이는 중만 본다")
    void firmwarePanelBlock_doesNotOpenTheFile() {
        assertThat(eligibility.firmwarePanelBlock(bios)).isEmpty();
        assertThat(eligibility.firmwarePanelBlock(withState(false, false))).contains("비활성인 펌웨어입니다.");

        given(guard.inUseReason(47L)).willReturn(Optional.of(BiosCollectionGuard.FIRMWARE_IN_USE));
        assertThat(eligibility.firmwarePanelBlock(bios)).contains(BiosCollectionGuard.FIRMWARE_IN_USE);

        verify(imagePort, never()).resolve(anyLong(), anyLong());
    }

    @Test
    @DisplayName("고르기 창의 서버 줄이 보는 사유는 서버의 사유 가운데 첫 것이다")
    void firstServerBlock() {
        assertThat(eligibility.firstServerBlock(server)).isEmpty();

        given(guard.assignAndStartBlockReason(server.getId())).willReturn(Optional.of("BIOS 자료 수집이 진행 중입니다."));
        assertThat(eligibility.firstServerBlock(server)).isEqualTo(eligibility.serverBlocks(server).stream().findFirst());
        assertThat(eligibility.firstServerBlock(server)).isPresent();
    }

    private BoardBIOS withState(boolean enabled, boolean deleted) {
        return BoardBIOS.builder().id(48L).boardModel(board).name("BIOS").version("F48")
                .isEnabled(enabled).isDeleted(deleted).build();
    }
}
