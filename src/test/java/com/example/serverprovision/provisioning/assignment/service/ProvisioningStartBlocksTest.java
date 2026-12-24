package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolutionProvider;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.exception.ProvisioningStartRejectedException;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.service.StartNetworkPolicy;
import com.example.serverprovision.execution.vo.StartNetworkBlock;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 개시 사유를 미할당, 메인보드, BIOS 설정, 굽기 목표의 내용 변경, 네트워크 순으로 모으고, 최고 관리자는 미검증만 검증 개시로 넘긴다. */
class ProvisioningStartBlocksTest {

    private static final UUID GUEST = UUID.randomUUID();
    private static final Set<Role> USER = Set.of(Role.USER);
    private static final Set<Role> SUPER = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);
    private static final String BIOS_BLOCKED = "BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 펌웨어 파일을 찾을 수 없습니다.";
    private static final String UNVERIFIED = "이 서버의 메인보드(MS73-HB1)는 아직 지원으로 승인되지 않았습니다. 최고 관리자가 지원으로 승인하거나 검증 개시해야 합니다.";

    private final SettingAssignmentSnapshotRepository assignments = mock(SettingAssignmentSnapshotRepository.class);
    private final GuestServerDetailRepository details = mock(GuestServerDetailRepository.class);
    private final StartNetworkPolicy network = mock(StartNetworkPolicy.class);
    private final BiosSettingApplicability biosSetting = mock(BiosSettingApplicability.class);
    private final com.example.serverprovision.execution.collection.service.BiosCollectionGuard collectionGuard = mock(com.example.serverprovision.execution.collection.service.BiosCollectionGuard.class);
    private final FirmwareResolutionProvider firmware = mock(FirmwareResolutionProvider.class);
    private final ProvisioningStartBlocks blocks = new ProvisioningStartBlocks(assignments, details, network, biosSetting, collectionGuard, firmware);
    private final GuestServerDetail detail = mock(GuestServerDetail.class);

    @BeforeEach
    void setUp() {
        given(details.findByGuestServer_Id(GUEST)).willReturn(Optional.of(detail));
        given(network.blocksOf(GUEST)).willReturn(List.of());
        given(biosSetting.startBlockReason(GUEST)).willReturn(Optional.empty());
        given(firmware.resolveFor(GUEST)).willReturn(Optional.empty());
    }

    private static final AxisResolution SELECTED = AxisResolution.selected(1L, "F31", "/fw/f.nsh");

    private void firmware(AxisResolution bios, AxisResolution bmc) {
        given(firmware.resolveFor(GUEST)).willReturn(Optional.of(new FirmwareResolution(bios, bmc)));
    }

    private void board(Vendor vendor, boolean supported) {
        BoardModel board = BoardModel.builder().id(1L).vendor(vendor).modelName("MS73-HB1").isEnabled(true).isDeleted(false).build();
        if (supported) {
            board.approveSupport("super", LocalDateTime.now());
        }
        given(detail.getBoardModel()).willReturn(board);
    }

    private void assigned(boolean value) {
        given(assignments.findByGuestServer_IdAndSupersededAtIsNull(GUEST))
                .willReturn(value ? Optional.of(mock(SettingAssignmentSnapshot.class)) : Optional.empty());
    }

    @Test
    @DisplayName("할당 · 지원 보드 · 대역 안이면 열림")
    void open() {
        assigned(true);
        board(Vendor.GIGABYTE, true);
        assertThat(blocks.of(GUEST, USER)).isEqualTo(new StartBlockVerdict(List.of(), false));
        assertThatCode(() -> blocks.assertStartable(GUEST, USER)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("사유 순서: 미할당, 메인보드, BIOS 설정, 굽기 목표의 내용 변경, 네트워크")
    void order() {
        assigned(false);
        board(Vendor.GIGABYTE, false);
        given(biosSetting.startBlockReason(GUEST)).willReturn(Optional.of(BIOS_BLOCKED));
        StartNetworkBlock outside = mock(StartNetworkBlock.class);
        given(outside.message()).willReturn("BMC 주소가 프로비저닝 허용 대역 밖에 있습니다.");
        given(network.blocksOf(GUEST)).willReturn(List.of(outside));

        firmware(SELECTED, AxisResolution.of(FirmwareAxisReason.CONTENT_CHANGED));

        assertThat(blocks.of(GUEST, USER).reasons()).containsExactly(ProvisioningStartBlocks.UNASSIGNED, UNVERIFIED,
                BIOS_BLOCKED, "BMC 펌웨어 파일의 내용이 등록한 때와 달라 자원 무결성 점검에서 내용 변경을 해결해야 합니다.",
                "BMC 주소가 프로비저닝 허용 대역 밖에 있습니다.");
    }

    @Test
    @DisplayName("BIOS 설정 사유: 화면의 사유 목록에 실리고, 개시 요청은 같은 문장의 409 로 거절된다")
    void biosSettingBlocked() {
        assigned(true);
        board(Vendor.GIGABYTE, true);
        given(biosSetting.startBlockReason(GUEST)).willReturn(Optional.of(BIOS_BLOCKED));

        assertThat(blocks.of(GUEST, USER)).isEqualTo(new StartBlockVerdict(List.of(BIOS_BLOCKED), false));
        assertThatThrownBy(() -> blocks.assertStartable(GUEST, USER)).isInstanceOf(ProvisioningStartRejectedException.class)
                .hasMessage(BIOS_BLOCKED);
    }

    @Test
    @DisplayName("굽기 목표의 내용 변경(HF67): 사유 목록에 실리고, 개시 요청은 같은 문장의 409 로 거절된다")
    void firmwareContentChanged() {
        assigned(true);
        board(Vendor.GIGABYTE, true);
        firmware(AxisResolution.of(FirmwareAxisReason.CONTENT_CHANGED), AxisResolution.of(FirmwareAxisReason.CONTENT_CHANGED));
        String bios = "BIOS 펌웨어 파일의 내용이 등록한 때와 달라 자원 무결성 점검에서 내용 변경을 해결해야 합니다.";
        String bmc = "BMC 펌웨어 파일의 내용이 등록한 때와 달라 자원 무결성 점검에서 내용 변경을 해결해야 합니다.";

        assertThat(blocks.of(GUEST, SUPER)).isEqualTo(new StartBlockVerdict(List.of(bios, bmc), false));
        assertThatThrownBy(() -> blocks.assertStartable(GUEST, SUPER)).isInstanceOf(ProvisioningStartRejectedException.class)
                .hasMessage(bios + " " + bmc);
    }

    @Test
    @DisplayName("다른 차단 사유(서명 불일치, 표식 없음)와 건너뜀은 개시를 막지 않는다. 굽기 단계 앞에서 기다린다")
    void otherFirmwareReasonsDoNotBlockStart() {
        assigned(true);
        board(Vendor.GIGABYTE, true);
        firmware(AxisResolution.of(FirmwareAxisReason.SIGNATURE_INVALID), AxisResolution.of(FirmwareAxisReason.NO_CANDIDATE));
        assertThat(blocks.of(GUEST, USER).reasons()).isEmpty();
        assertThatCode(() -> blocks.assertStartable(GUEST, USER)).doesNotThrowAnyException();

        firmware(AxisResolution.of(FirmwareAxisReason.MARKER_MISSING), SELECTED);
        assertThat(blocks.of(GUEST, USER).reasons()).isEmpty();
    }

    @Test
    @DisplayName("BIOS 설정 사유는 최고 관리자의 검증 개시에도 그대로 남는다")
    void biosSettingBlocked_evenForVerificationStart() {
        assigned(true);
        board(Vendor.GIGABYTE, false);
        given(biosSetting.startBlockReason(GUEST)).willReturn(Optional.of(BIOS_BLOCKED));

        assertThat(blocks.of(GUEST, SUPER)).isEqualTo(new StartBlockVerdict(List.of(BIOS_BLOCKED), true));
        assertThatThrownBy(() -> blocks.assertStartable(GUEST, SUPER)).hasMessage(BIOS_BLOCKED);
    }

    @Test
    @DisplayName("미검증: 사용자는 막히고(409), 최고 관리자는 검증 개시로 넘긴다")
    void unverified() {
        assigned(true);
        board(Vendor.GIGABYTE, false);
        assertThat(blocks.of(GUEST, USER).reasons()).containsExactly(UNVERIFIED);
        assertThatThrownBy(() -> blocks.assertStartable(GUEST, USER)).isInstanceOf(ProvisioningStartRejectedException.class)
                .hasMessage(UNVERIFIED);

        assertThat(blocks.of(GUEST, SUPER)).isEqualTo(new StartBlockVerdict(List.of(), true));
        assertThatCode(() -> blocks.assertStartable(GUEST, SUPER)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("최고 관리자: 다른 사유가 남아 있어도 미검증 보드면 검증 개시 경고를 함께 낸다(CP5 O-1)")
    void superAdminSeesUnverifiedWithOtherReasons() {
        assigned(false);
        board(Vendor.GIGABYTE, false);
        StartBlockVerdict verdict = blocks.of(GUEST, SUPER);
        assertThat(verdict.reasons()).containsExactly(ProvisioningStartBlocks.UNASSIGNED);
        assertThat(verdict.verificationStart()).isTrue();
    }

    @Test
    @DisplayName("미할당은 보드보다 먼저 409")
    void unassignedFirst() {
        assigned(false);
        board(Vendor.GIGABYTE, false);
        assertThatThrownBy(() -> blocks.assertStartable(GUEST, USER)).hasMessageContaining("할당되지 않은");
    }
    @Test
    @DisplayName("BIOS 자료 수집이 막는 서버: 사유 목록의 맨 앞에 실리고 개시 요청은 그 사유로 거절된다")
    void biosCollectionBlocks() {
        assigned(true);
        board(Vendor.GIGABYTE, true);
        given(collectionGuard.assignAndStartBlockReason(GUEST))
                .willReturn(Optional.of("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));

        assertThat(blocks.of(GUEST, USER).reasons()).containsExactly("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> blocks.assertStartable(GUEST, USER))
                .isInstanceOf(com.example.serverprovision.execution.exception.ProvisioningStartRejectedException.class)
                .hasMessage("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
    }

}
