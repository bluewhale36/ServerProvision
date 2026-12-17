package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.ApprovedBiosLockedException;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.domain.BiosMenuCoverage;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialUploadFormResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialsResponse;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSummary;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser;
import com.example.serverprovision.provisioning.service.BiosSetupLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.registryJson;
import static com.example.serverprovision.support.BiosMaterialFixtures.registrySummary;
import static com.example.serverprovision.support.BiosMaterialFixtures.setupDataSummary;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedRegistry;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedSetupData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** BIOS 펌웨어 목록 셋째 칸의 BIOS 자료 필드. 펌웨어마다 한 벌이고 휴지통 펌웨어는 빠진다. */
class BiosMaterialQueryServiceTest {

    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);
    private static final Set<Role> USER = Set.of(Role.USER);
    private static final List<Long> IDS = List.of(7L, 8L, 9L);

    private final BoardModelRepository boardModelRepository = mock(BoardModelRepository.class);
    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosRegistrySnapshotRepository registryRepository = mock(BiosRegistrySnapshotRepository.class);
    private final BiosSetupDataSnapshotRepository setupDataRepository = mock(BiosSetupDataSnapshotRepository.class);
    private final BiosFirmwareUseProbe firmwareUseProbe = mock(BiosFirmwareUseProbe.class);
    private final BiosMaterialQueryService service = new BiosMaterialQueryService(boardModelRepository, biosRepository,
            registryRepository, setupDataRepository, new BiosSetupLoader(new BiosRegistryParser(), new BiosSetupDataParser()),
            firmwareUseProbe);

    private final BoardModel board = board(5L, "MS04-CE0");
    private final BoardBIOS unverified = firmware(7L, board, "F31");
    private final BoardBIOS approved = approvedFirmware(8L, board, "F30");
    private final BoardBIOS trashed = BoardBIOS.builder().id(9L).boardModel(board).name("BIOS F29").version("F29")
            .versionRank(9).isEnabled(true).isDeleted(true).build();

    @BeforeEach
    void setUp() {
        given(biosRepository.findAllById(IDS)).willReturn(List.of(unverified, approved, trashed));
        given(registryRepository.findByBoardBios_IdIn(IDS, BiosRegistrySummary.class)).willReturn(List.of(
                registrySummary(71L, 7L, BiosMaterialOrigin.UPLOADED, 12),
                registrySummary(81L, 8L, BiosMaterialOrigin.TRANSFERRED, 1)));
        given(setupDataRepository.findByBoardBios_IdIn(IDS, BiosSetupDataSummary.class)).willReturn(List.of(
                setupDataSummary(82L, 8L, BiosMaterialOrigin.TRANSFERRED, 1)));
        given(registryRepository.findById(81L))
                .willReturn(Optional.of(uploadedRegistry(81L, approved, registryJson("Disable", "Enable"))));
        given(setupDataRepository.findById(82L)).willReturn(Optional.of(uploadedSetupData(82L, approved)));
    }

    @Test
    @DisplayName("관리자: 휴지통 펌웨어는 빠진다. 올린 속성 JSON 칸은 출처, 올린 사람, 속성 수를 들고 지울 수 있다")
    void admin_uploadedCell() {
        Map<Long, BiosMaterialsResponse> rows = service.forFirmwares(IDS, ADMIN);

        assertThat(rows).containsOnlyKeys(7L, 8L);
        BiosMaterialsResponse row = rows.get(7L);
        assertThat(row.canUpload()).isTrue();
        assertThat(row.registry().badge()).isEqualTo("2026-11-30 업로드");
        assertThat(row.registry().source()).isEqualTo("ops");
        assertThat(row.registry().sourceIsAddress()).isFalse();
        assertThat(row.registry().countLabel()).isEqualTo("속성 12개");
        assertThat(row.registry().deletable()).isTrue();
        assertThat(row.registry().kindPath()).isEqualTo("registry");
        assertThat(row.setupData()).isNull();
        assertThat(row.coverageLines()).isEmpty();
    }

    @Test
    @DisplayName("사용자 등급: 행은 그대로 그리고 올리기 사유를 싣는다. 지우기는 그리지 않는다")
    void user_blocked() {
        BiosMaterialsResponse row = service.forFirmwares(IDS, USER).get(7L);

        assertThat(row.canUpload()).isFalse();
        assertThat(row.uploadBlockReason()).isEqualTo("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.");
        assertThat(row.registry().deletable()).isFalse();
    }

    @Test
    @DisplayName("승인된 펌웨어: 자료가 잠긴다. 넘긴 자료는 날짜 없는 배지를 쓰고 두 자료의 대조 줄이 붙는다")
    void approved_lockedWithCoverage() {
        BiosMaterialsResponse row = service.forFirmwares(IDS, ADMIN).get(8L);

        assertThat(row.uploadBlockReason()).isEqualTo("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.");
        assertThat(row.registry().badge()).isEqualTo("배포 이관");
        assertThat(row.registry().source()).isNull();
        assertThat(row.registry().deletable()).isFalse();
        assertThat(row.setupData().countLabel()).isEqualTo("페이지 1개");
        assertThat(row.coverageLines()).containsExactly("메뉴 XML 에 놓인 속성 1개", "편집 화면에 덧붙이는 속성 0개");
    }

    @Test
    @DisplayName("대조 줄: 앞의 두 줄은 늘 있고, 편집 화면에 보이지 않는 속성과 속성 JSON 에 없는 속성은 있을 때만 줄을 더한다")
    void coverageLines() {
        assertThat(BiosMaterialQueryService.coverageLines(new BiosMenuCoverage(4100, 221, 0, 0)))
                .containsExactly("메뉴 XML 에 놓인 속성 4100개", "편집 화면에 덧붙이는 속성 221개");
        assertThat(BiosMaterialQueryService.coverageLines(new BiosMenuCoverage(10, 2, 3, 0)))
                .containsExactly("메뉴 XML 에 놓인 속성 10개", "편집 화면에 덧붙이는 속성 2개", "편집 화면에 보이지 않는 속성 3개");
        assertThat(BiosMaterialQueryService.coverageLines(new BiosMenuCoverage(10, 0, 3, 5)))
                .containsExactly("메뉴 XML 에 놓인 속성 10개", "편집 화면에 덧붙이는 속성 0개",
                        "편집 화면에 보이지 않는 속성 3개", "속성 JSON 에 없는 속성 5개");
        assertThat(BiosMaterialQueryService.coverageLines(new BiosMenuCoverage(10, 0, 0, 5)))
                .containsExactly("메뉴 XML 에 놓인 속성 10개", "편집 화면에 덧붙이는 속성 0개", "속성 JSON 에 없는 속성 5개");
    }

    @Test
    @DisplayName("대조 줄은 두 행의 id 로 한 번만 만든다. 목록을 다시 열어도 본문을 다시 읽지 않는다")
    void coverageIsCached() {
        service.forFirmwares(IDS, ADMIN);
        service.forFirmwares(IDS, ADMIN);

        verify(registryRepository, times(1)).findById(81L);
        verify(setupDataRepository, times(1)).findById(82L);
    }

    @Test
    @DisplayName("읽을 수 없는 자료: 예외를 내지 않고 대조 줄에 그 사실을 적는다. 그 펌웨어의 올리기와 지우기는 살아 있고 다른 펌웨어의 행은 그대로다")
    void unreadableMaterials_keepTheListOpenAndTheWayBack() {
        given(setupDataRepository.findByBoardBios_IdIn(IDS, BiosSetupDataSummary.class)).willReturn(List.of(
                setupDataSummary(72L, 7L, BiosMaterialOrigin.UPLOADED, 1),
                setupDataSummary(82L, 8L, BiosMaterialOrigin.TRANSFERRED, 1)));
        // UTF-16 파일을 UTF-8 로 풀어 저장했을 때의 꼴. 첫 글자부터 JSON 이 아니다
        given(registryRepository.findById(71L)).willReturn(Optional.of(uploadedRegistry(71L, unverified, "��{\u0000")));
        given(setupDataRepository.findById(72L)).willReturn(Optional.of(uploadedSetupData(72L, unverified)));

        Map<Long, BiosMaterialsResponse> rows = service.forFirmwares(IDS, ADMIN);
        service.forFirmwares(IDS, ADMIN);

        BiosMaterialsResponse broken = rows.get(7L);
        assertThat(broken.coverageLines()).containsExactly("BIOS 자료를 읽을 수 없습니다. 자료를 다시 올려야 합니다.");
        assertThat(broken.canUpload()).isTrue();
        assertThat(broken.registry().deletable()).isTrue();
        assertThat(broken.setupData().deletable()).isTrue();
        assertThat(rows.get(8L).coverageLines()).containsExactly("메뉴 XML 에 놓인 속성 1개", "편집 화면에 덧붙이는 속성 0개");
        // 읽지 못한 것도 두 행의 id 로 기억한다. 목록을 열 때마다 같은 본문을 다시 읽지 않는다
        verify(registryRepository, times(1)).findById(71L);
    }

    @Test
    @DisplayName("올리기 화면: 대상 펌웨어를 보인다. 사용자 등급은 403, 승인된 펌웨어는 409, 휴지통이거나 다른 보드의 펌웨어와 휴지통 보드는 404 다")
    void uploadForm() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(5L)).willReturn(Optional.of(board));
        given(boardModelRepository.findByIdAndIsDeletedFalse(6L)).willReturn(Optional.empty());
        given(biosRepository.findByIdAndBoardModel_Id(7L, 5L)).willReturn(Optional.of(unverified));
        given(biosRepository.findByIdAndBoardModel_Id(8L, 5L)).willReturn(Optional.of(approved));
        given(biosRepository.findByIdAndBoardModel_Id(9L, 5L)).willReturn(Optional.of(trashed));
        given(biosRepository.findByIdAndBoardModel_Id(77L, 5L)).willReturn(Optional.empty());

        BiosMaterialUploadFormResponse form = service.uploadForm(5L, 7L, ADMIN);
        assertThat(form.firmwareLabel()).isEqualTo("Gigabyte MS04-CE0 F31");
        assertThat(form.boardId()).isEqualTo(5L);
        assertThat(form.biosId()).isEqualTo(7L);

        assertThatThrownBy(() -> service.uploadForm(5L, 7L, USER)).isInstanceOf(BiosAccessDeniedException.class);
        // 제출하면 반드시 거절될 화면은 열지 않는다. 등급이 모자라면 잠금보다 등급 사유가 먼저다
        assertThatThrownBy(() -> service.uploadForm(5L, 8L, ADMIN)).isInstanceOf(ApprovedBiosLockedException.class);
        assertThatThrownBy(() -> service.uploadForm(5L, 8L, USER)).isInstanceOf(BiosAccessDeniedException.class);
        assertThatThrownBy(() -> service.uploadForm(5L, 9L, ADMIN)).isInstanceOf(BiosNotFoundException.class);
        assertThatThrownBy(() -> service.uploadForm(5L, 77L, ADMIN)).isInstanceOf(BiosNotFoundException.class);
        assertThatThrownBy(() -> service.uploadForm(6L, 7L, ADMIN)).isInstanceOf(BoardModelNotFoundException.class);
    }

    @Test
    @DisplayName("자료 둘이 모두 BMC 에서 받은 것이면 올리기 버튼을 막고 사유를 싣는다. 하나만 받은 것이면 막지 않는다(S25-5-2 CP5 D-1)")
    void capturedPair_blocksUploadButton() {
        given(registryRepository.findByBoardBios_IdIn(IDS, BiosRegistrySummary.class)).willReturn(List.of(
                registrySummary(71L, 7L, BiosMaterialOrigin.CAPTURED, 287)));
        given(setupDataRepository.findByBoardBios_IdIn(IDS, BiosSetupDataSummary.class)).willReturn(List.of(
                setupDataSummary(72L, 7L, BiosMaterialOrigin.CAPTURED, 750)));
        given(registryRepository.findById(71L))
                .willReturn(Optional.of(uploadedRegistry(71L, unverified, registryJson("Disable", "Enable"))));
        given(setupDataRepository.findById(72L)).willReturn(Optional.of(uploadedSetupData(72L, unverified)));

        BiosMaterialsResponse both = service.forFirmwares(IDS, ADMIN).get(7L);
        assertThat(both.canUpload()).isFalse();
        assertThat(both.uploadBlockReason()).isEqualTo("BMC 에서 받은 자료가 이미 있습니다.");

        given(setupDataRepository.findByBoardBios_IdIn(IDS, BiosSetupDataSummary.class)).willReturn(List.of());
        assertThat(service.forFirmwares(IDS, ADMIN).get(7L).canUpload()).isTrue();
    }

    @Test
    @DisplayName("올리기 화면: 자료 둘이 모두 BMC 에서 받은 것이면 열리지 않는다(409). 제출하면 반드시 거절될 화면이다")
    void uploadForm_capturedPair() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(5L)).willReturn(Optional.of(board));
        given(biosRepository.findByIdAndBoardModel_Id(7L, 5L)).willReturn(Optional.of(unverified));
        given(registryRepository.findByBoardBios_Id(7L))
                .willReturn(Optional.of(com.example.serverprovision.support.BiosMaterialFixtures.capturedRegistry(71L, unverified, "{}")));
        given(setupDataRepository.findByBoardBios_Id(7L)).willReturn(Optional.empty());

        assertThat(service.uploadForm(5L, 7L, ADMIN)).isNotNull();

        var capturedMenu = org.mockito.Mockito.mock(
                com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot.class);
        given(capturedMenu.getOrigin()).willReturn(BiosMaterialOrigin.CAPTURED);
        given(setupDataRepository.findByBoardBios_Id(7L)).willReturn(Optional.of(capturedMenu));

        assertThatThrownBy(() -> service.uploadForm(5L, 7L, ADMIN))
                .isInstanceOf(com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialConflictException.class)
                .hasMessage("BMC 에서 받은 자료가 이미 있습니다.");
    }

    @Test
    @DisplayName("다른 작업이 쓰는 펌웨어: 올리기 버튼을 그 사유로 막고 자료의 지우기를 그리지 않는다. 서버의 가드와 같은 문장이다(S25-5-3)")
    void inUse_blocksUploadAndDelete() {
        given(firmwareUseProbe.inUseReason(7L)).willReturn(Optional.of("이 펌웨어로 BIOS 자료 수집이 진행 중입니다."));

        BiosMaterialsResponse row = service.forFirmwares(IDS, ADMIN).get(7L);

        assertThat(row.canUpload()).isFalse();
        assertThat(row.uploadBlockReason()).isEqualTo("이 펌웨어로 BIOS 자료 수집이 진행 중입니다.");
        assertThat(row.registry().deletable()).isFalse();
        // 쓰이지 않는 펌웨어는 그대로다
        assertThat(service.forFirmwares(IDS, ADMIN).get(8L).uploadBlockReason()).isNotEqualTo(row.uploadBlockReason());
    }

    @Test
    @DisplayName("올리기 화면: 다른 작업이 쓰는 펌웨어면 열리지 않는다(409). 올리기 요청과 같은 판정이다(S25-5-3)")
    void uploadForm_inUse() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(5L)).willReturn(Optional.of(board));
        given(biosRepository.findByIdAndBoardModel_Id(7L, 5L)).willReturn(Optional.of(unverified));
        given(firmwareUseProbe.inUseReason(7L)).willReturn(Optional.of("이 펌웨어로 BIOS 자료 수집이 진행 중입니다."));

        assertThatThrownBy(() -> service.uploadForm(5L, 7L, ADMIN))
                .isInstanceOf(com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException.class)
                .hasMessage("이 펌웨어로 BIOS 자료 수집이 진행 중입니다.");
    }
}
