package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.management.bios.spi.BiosCompatibleTemplateAdder;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.bios.exception.BiosFirmwareApprovalRejectedException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 승인과 승인 취소. 검사 순서는 펌웨어 404, 등급 403, 상태와 전제 409 다. */
class BiosFirmwareApprovalServiceTest {

    private static final Set<Role> SUPER = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);
    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);

    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosMaterialPresence materials = mock(BiosMaterialPresence.class);
    private final com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe firmwareUseProbe = mock(com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe.class);
    private final BiosCompatibleTemplateAdder compatibleTemplateAdder = mock(BiosCompatibleTemplateAdder.class);
    private final BiosFirmwareApprovalService service = new BiosFirmwareApprovalService(biosRepository,
            new BiosFirmwareApprovalPolicy(materials, firmwareUseProbe), compatibleTemplateAdder,
            Clock.fixed(Instant.parse("2026-11-30T05:00:00Z"), ZoneId.of("Asia/Seoul")));

    private final BoardModel board = board(5L, "MS04-CE0");
    private final BoardBIOS unverified = firmware(7L, board, "F32");
    private final BoardBIOS approved = approvedFirmware(8L, board, "F31");

    @BeforeEach
    void setUp() {
        given(biosRepository.findByIdAndBoardModel_Id(7L, 5L)).willReturn(Optional.of(unverified));
        given(biosRepository.findByIdAndBoardModel_Id(8L, 5L)).willReturn(Optional.of(approved));
        given(biosRepository.findByIdAndBoardModel_Id(7L, 6L)).willReturn(Optional.empty());
        given(materials.hasBoth(7L)).willReturn(true);
    }

    @Test
    @DisplayName("승인: 미검증 펌웨어를 승인으로 바꾸고 누가 언제 했는지 남긴다")
    void approve() {
        service.approve(5L, 7L, List.of(), SUPER, "root");

        assertThat(unverified.isApproved()).isTrue();
        assertThat(unverified.getApproval().getChangedBy()).isEqualTo("root");
        assertThat(unverified.getApproval().getChangedAt()).isEqualTo(LocalDateTime.of(2026, 11, 30, 14, 0));
    }

    @Test
    @DisplayName("승인 취소: 승인된 펌웨어를 미검증으로 되돌리고 그 전이를 남긴다")
    void revoke() {
        service.revoke(5L, 8L, SUPER, "root");

        assertThat(approved.isApproved()).isFalse();
        assertThat(approved.getApproval().getChangedBy()).isEqualTo("root");
        assertThat(approved.getApproval().getChangedAt()).isEqualTo(LocalDateTime.of(2026, 11, 30, 14, 0));
    }

    @Test
    @DisplayName("404 가 먼저다: 없는 펌웨어와 다른 보드의 펌웨어를 가리키는 주소는 등급과 무관하게 404 다")
    void notFound_first() {
        assertThatThrownBy(() -> service.approve(6L, 7L, List.of(), ADMIN, "ops")).isInstanceOf(BiosNotFoundException.class);
        assertThatThrownBy(() -> service.revoke(6L, 7L, SUPER, "root")).isInstanceOf(BiosNotFoundException.class);
        assertThat(unverified.isApproved()).isFalse();
    }

    @Test
    @DisplayName("403: 관리자 등급은 승인도 승인 취소도 못 한다. 전제가 모자라도 등급 사유가 먼저다")
    void forbidden_beforeConflict() {
        given(materials.hasBoth(7L)).willReturn(false);

        assertThatThrownBy(() -> service.approve(5L, 7L, List.of(), ADMIN, "ops"))
                .isInstanceOf(BiosAccessDeniedException.class).hasMessage("승인은 최고 관리자만 할 수 있습니다.");
        assertThatThrownBy(() -> service.revoke(5L, 8L, ADMIN, "ops")).isInstanceOf(BiosAccessDeniedException.class);
        assertThat(approved.isApproved()).isTrue();
    }

    @Test
    @DisplayName("409: 자료가 모자란 펌웨어, 비활성 펌웨어, 휴지통 펌웨어, 이미 승인된 펌웨어는 승인할 수 없다")
    void approveConflicts() {
        given(materials.hasBoth(7L)).willReturn(false);
        assertThatThrownBy(() -> service.approve(5L, 7L, List.of(), SUPER, "root"))
                .isInstanceOf(BiosFirmwareApprovalRejectedException.class)
                .hasMessage(BiosFirmwareApprovalBlock.MATERIALS_MISSING.message());

        BoardBIOS disabled = BoardBIOS.builder().id(9L).boardModel(board).name("BIOS F30").version("F30")
                .isEnabled(false).isDeleted(false).build();
        given(biosRepository.findByIdAndBoardModel_Id(9L, 5L)).willReturn(Optional.of(disabled));
        assertThatThrownBy(() -> service.approve(5L, 9L, List.of(), SUPER, "root"))
                .hasMessage("비활성 펌웨어는 승인할 수 없습니다.");

        BoardBIOS trashed = BoardBIOS.builder().id(10L).boardModel(board).name("BIOS F29").version("F29")
                .isEnabled(true).isDeleted(true).build();
        given(biosRepository.findByIdAndBoardModel_Id(10L, 5L)).willReturn(Optional.of(trashed));
        assertThatThrownBy(() -> service.approve(5L, 10L, List.of(), SUPER, "root"))
                .hasMessage("휴지통에 있는 펌웨어는 승인할 수 없습니다.");

        assertThatThrownBy(() -> service.approve(5L, 8L, List.of(), SUPER, "root")).hasMessage("이미 승인된 펌웨어입니다.");
        assertThat(disabled.isApproved()).isFalse();
        assertThat(trashed.isApproved()).isFalse();
    }

    @Test
    @DisplayName("409: 자료 두 가지가 있어도 읽을 수 없는 펌웨어는 승인할 수 없다. 승인 상태가 바뀌지 않는다")
    void approveConflict_unreadableMaterials() {
        given(materials.areUnreadable(unverified)).willReturn(true);

        assertThatThrownBy(() -> service.approve(5L, 7L, List.of(), SUPER, "root"))
                .isInstanceOf(BiosFirmwareApprovalRejectedException.class)
                .hasMessage("BIOS 자료를 읽을 수 없는 펌웨어는 승인할 수 없습니다.");
        assertThat(unverified.isApproved()).isFalse();
    }

    @Test
    @DisplayName("409: 내용 변경을 수용하기 전에 받은 자료로는 승인할 수 없다. 승인 상태가 바뀌지 않는다")
    void approveConflict_staleMaterials() {
        given(materials.predateAcceptedContent(7L)).willReturn(true);

        assertThatThrownBy(() -> service.approve(5L, 7L, List.of(), SUPER, "root"))
                .isInstanceOf(BiosFirmwareApprovalRejectedException.class)
                .hasMessage(BiosFirmwareApprovalBlock.MATERIALS_STALE.message());
        assertThat(unverified.isApproved()).isFalse();
    }

    @Test
    @DisplayName("409: 미검증 펌웨어의 승인은 취소할 수 없다")
    void revokeConflict() {
        assertThatThrownBy(() -> service.revoke(5L, 7L, SUPER, "root"))
                .isInstanceOf(BiosFirmwareApprovalRejectedException.class)
                .hasMessage("승인된 펌웨어만 승인을 취소할 수 있습니다.");
    }
    @Test
    @DisplayName("쓰이는 중인 펌웨어: 승인과 승인 취소를 그 사유로 409 로 거절한다. 승인 상태가 바뀌지 않는다")
    void inUse() {
        given(firmwareUseProbe.inUseReason(7L)).willReturn(Optional.of("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));
        given(firmwareUseProbe.inUseReason(8L)).willReturn(Optional.of("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.approve(5L, 7L, List.of(), SUPER, "root"))
                .isInstanceOf(com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException.class).hasMessage("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.revoke(5L, 8L, SUPER, "root"))
                .isInstanceOf(com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException.class);

        assertThat(unverified.isApproved()).isFalse();
        assertThat(approved.isApproved()).isTrue();
    }


    @Test
    @DisplayName("승인과 호환 추가: 승인한 그 펌웨어를 창구에 넘기고 더한 템플릿 수를 돌려준다. 고른 것이 없으면 창구를 부르지 않는다")
    void approveWithTemplates() {
        given(compatibleTemplateAdder.addCompatible(unverified, List.of(3L, 4L))).willAnswer(call -> {
            assertThat(unverified.isApproved()).isTrue(); // 창구는 이미 승인된 펌웨어를 받는다
            return 2;
        });

        assertThat(service.approve(5L, 7L, List.of(3L, 4L), SUPER, "root")).isEqualTo(2);

        unverified.revokeApproval("root", LocalDateTime.of(2026, 11, 30, 14, 0));
        assertThat(service.approve(5L, 7L, List.of(), SUPER, "root")).isZero();
        org.mockito.Mockito.verify(compatibleTemplateAdder, org.mockito.Mockito.times(1)).addCompatible(any(), any());
    }

    @Test
    @DisplayName("승인과 호환 추가: 창구가 거절하면 그 예외가 그대로 나간다. 잡아 넘기지 않아야 승인까지 되돌려진다")
    void approvePropagatesAdderRejection() {
        given(compatibleTemplateAdder.addCompatible(any(), any())).willThrow(new IllegalStateException("거절"));

        assertThatThrownBy(() -> service.approve(5L, 7L, List.of(3L), SUPER, "root"))
                .isInstanceOf(IllegalStateException.class).hasMessage("거절");
    }

    @Test
    @DisplayName("승인 전제에 걸리면 템플릿을 건드리지 않는다")
    void approveBlockedBeforeTemplates() {
        given(materials.hasBoth(7L)).willReturn(false);

        assertThatThrownBy(() -> service.approve(5L, 7L, List.of(3L), SUPER, "root"))
                .isInstanceOf(BiosFirmwareApprovalRejectedException.class);
        org.mockito.Mockito.verifyNoInteractions(compatibleTemplateAdder);
    }
}
