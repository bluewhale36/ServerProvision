package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 승인과 승인 취소의 판정. 셋째 칸 버튼의 비활성 사유와 서버의 403, 409 가 이 판정을 함께 쓴다. */
class BiosFirmwareApprovalPolicyTest {

    private static final Set<Role> SUPER = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);
    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);

    private final com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe firmwareUseProbe =
            org.mockito.Mockito.mock(com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe.class);
    private final BiosMaterialPresence materials = mock(BiosMaterialPresence.class);
    private final BiosFirmwareApprovalPolicy policy = new BiosFirmwareApprovalPolicy(materials, firmwareUseProbe);
    private final BoardModel board = board(5L, "MS04-CE0");

    private BoardBIOS withState(long id, boolean enabled, boolean deleted) {
        return BoardBIOS.builder().id(id).boardModel(board).name("BIOS").version("F" + id)
                .versionRank((int) id).isEnabled(enabled).isDeleted(deleted).build();
    }

    @Test
    @DisplayName("권한: 승인과 승인 취소는 최고 관리자만 한다. 관리자와 사용자에게는 같은 사유를 낸다")
    void permission() {
        assertThat(policy.permissionBlock(SUPER)).isEmpty();
        assertThat(policy.permissionBlock(ADMIN)).contains("승인은 최고 관리자만 할 수 있습니다.");
        assertThat(policy.permissionBlock(Set.of(Role.USER))).contains(BiosAction.APPROVAL_CHANGE.deniedMessage());
        assertThat(policy.permissionBlock(null)).isPresent();
    }

    @Test
    @DisplayName("승인 전제의 순서: 이미 승인, 휴지통, 비활성, 자료 두 가지, 자료를 읽을 수 있는지. 처음 걸린 사유 하나를 낸다")
    void approveBlock_order() {
        given(materials.hasBoth(1L)).willReturn(true);
        assertThat(policy.approveBlock(firmware(1L, board, "F32"))).isEmpty();

        BoardBIOS broken = firmware(6L, board, "F28");
        BoardBIOS missing = firmware(5L, board, "F29");
        given(materials.hasBoth(6L)).willReturn(true);
        given(materials.areUnreadable(broken)).willReturn(true);
        assertThat(policy.approveBlock(broken)).contains(BiosFirmwareApprovalBlock.MATERIALS_UNREADABLE);
        assertThat(policy.approveBlock(missing)).contains(BiosFirmwareApprovalBlock.MATERIALS_MISSING);
        verify(materials, never()).areUnreadable(missing);   // 자료가 모자라면 읽어 보지 않는다

        assertThat(policy.approveBlock(approvedFirmware(2L, board, "F31")))
                .contains(BiosFirmwareApprovalBlock.ALREADY_APPROVED);
        assertThat(policy.approveBlock(withState(3L, false, true))).contains(BiosFirmwareApprovalBlock.TRASHED);
        assertThat(policy.approveBlock(withState(4L, false, false))).contains(BiosFirmwareApprovalBlock.DISABLED);
        assertThat(policy.approveBlock(firmware(5L, board, "F29"))).contains(BiosFirmwareApprovalBlock.MATERIALS_MISSING);

        verify(materials, never()).hasBoth(3L);   // 앞에서 걸리면 자료를 묻지 않는다
        verify(materials, never()).hasBoth(4L);
    }

    @Test
    @DisplayName("내용 변경을 수용하기 전에 받은 자료: 자료가 둘 다 있어도 승인을 막고, 읽을 수 있는지는 보지 않는다. 다시 받으면 풀린다")
    void approveBlock_staleMaterials() {
        BoardBIOS accepted = firmware(7L, board, "F29");
        given(materials.hasBoth(7L)).willReturn(true);
        given(materials.predateAcceptedContent(7L)).willReturn(true);

        assertThat(policy.approveBlock(accepted)).contains(BiosFirmwareApprovalBlock.MATERIALS_STALE);
        assertThat(policy.actionBlock(accepted, SUPER)).contains(BiosFirmwareApprovalBlock.MATERIALS_STALE.message());
        verify(materials, never()).areUnreadable(accepted);

        given(materials.predateAcceptedContent(7L)).willReturn(false);   // 다시 수집하거나 올린 뒤
        assertThat(policy.approveBlock(accepted)).isEmpty();

        BoardBIOS missing = firmware(5L, board, "F28");
        assertThat(policy.approveBlock(missing)).contains(BiosFirmwareApprovalBlock.MATERIALS_MISSING);
        verify(materials, never()).predateAcceptedContent(5L);   // 자료가 모자라면 받은 때를 묻지 않는다
    }

    @Test
    @DisplayName("사유 문구는 화면에 그대로 나간다")
    void blockMessages() {
        assertThat(BiosFirmwareApprovalBlock.TRASHED.message()).isEqualTo("휴지통에 있는 펌웨어는 승인할 수 없습니다.");
        assertThat(BiosFirmwareApprovalBlock.DISABLED.message()).isEqualTo("비활성 펌웨어는 승인할 수 없습니다.");
        assertThat(BiosFirmwareApprovalBlock.MATERIALS_MISSING.message())
                .isEqualTo("속성 JSON 과 메뉴 XML 이 모두 있어야 승인할 수 있습니다.");
        assertThat(BiosFirmwareApprovalBlock.MATERIALS_STALE.message())
                .isEqualTo("내용이 바뀌기 전에 받은 BIOS 자료입니다. 자료를 다시 받은 뒤에 승인할 수 있습니다.");
        assertThat(BiosFirmwareApprovalBlock.MATERIALS_UNREADABLE.message())
                .isEqualTo("BIOS 자료를 읽을 수 없는 펌웨어는 승인할 수 없습니다.");
        assertThat(BiosFirmwareApprovalBlock.ALREADY_APPROVED.message()).isEqualTo("이미 승인된 펌웨어입니다.");
        assertThat(BiosFirmwareApprovalBlock.NOT_APPROVED.message()).isEqualTo("승인된 펌웨어만 승인을 취소할 수 있습니다.");
    }

    @Test
    @DisplayName("승인 취소는 승인된 펌웨어에만 한다. 휴지통에 있어도 취소할 수 있다")
    void revokeBlock() {
        assertThat(policy.revokeBlock(approvedFirmware(1L, board, "F31"))).isEmpty();
        assertThat(policy.revokeBlock(firmware(2L, board, "F32"))).contains(BiosFirmwareApprovalBlock.NOT_APPROVED);

        BoardBIOS trashedApproved = approvedFirmware(3L, board, "F30");
        trashedApproved.softDelete();
        assertThat(policy.revokeBlock(trashedApproved)).isEmpty();
    }

    @Test
    @DisplayName("버튼의 사유: 등급이 먼저다. 등급이 되면 지금 상태에서 할 수 있는 동작(승인 또는 승인 취소)의 사유를 낸다")
    void actionBlock() {
        BoardBIOS unverified = firmware(1L, board, "F32");
        BoardBIOS approved = approvedFirmware(2L, board, "F31");
        given(materials.hasBoth(1L)).willReturn(false);

        assertThat(policy.actionBlock(unverified, ADMIN)).contains("승인은 최고 관리자만 할 수 있습니다.");
        assertThat(policy.actionBlock(unverified, SUPER)).contains("속성 JSON 과 메뉴 XML 이 모두 있어야 승인할 수 있습니다.");
        assertThat(policy.actionBlock(approved, SUPER)).isEmpty();
        assertThat(policy.actionBlock(approved, ADMIN)).contains("승인은 최고 관리자만 할 수 있습니다.");

        given(materials.hasBoth(1L)).willReturn(true);
        assertThat(policy.actionBlock(unverified, SUPER)).isEmpty();
    }
    @Test
    @DisplayName("쓰이는 중인 펌웨어: 화면의 버튼 사유가 권한 다음, 승인 전제보다 앞에 온다")
    void actionBlock_inUse() {
        BoardBIOS target = firmware(1L, board, "F32");
        given(materials.hasBoth(1L)).willReturn(true);
        given(firmwareUseProbe.inUseReason(1L)).willReturn(java.util.Optional.of("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));

        assertThat(policy.actionBlock(target, SUPER)).contains("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
        assertThat(policy.actionBlock(target, ADMIN)).contains(BiosAction.APPROVAL_CHANGE.deniedMessage());
        assertThat(policy.inUseBlock(target)).contains("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
    }

}
