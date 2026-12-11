package com.example.serverprovision.management.bios.entity;

import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalStatus;
import com.example.serverprovision.management.bios.exception.ApprovedBiosLockedException;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BIOS 펌웨어의 승인 상태와 승인 뒤 잠금. 엔티티가 스스로 지키는 규칙이다. */
class BoardBiosApprovalTest {

    private final BoardModel board = board(5L, "MS04-CE0");

    @Test
    @DisplayName("새로 등록한 펌웨어는 미검증이다. 바꾼 사람과 시각이 없고 굽기 목표가 아니다")
    void newFirmwareIsUnverified() {
        BoardBIOS bios = firmware(1L, board, "F32");

        assertThat(bios.isApproved()).isFalse();
        assertThat(bios.isUsable()).isFalse();
        assertThat(bios.getApproval().getStatus()).isEqualTo(BiosFirmwareApprovalStatus.UNVERIFIED);
        assertThat(bios.getApproval().getStatus().label()).isEqualTo("미검증");
        assertThat(bios.getApproval().getChangedAt()).isNull();
        assertThat(bios.getApproval().getChangedBy()).isNull();
        assertThat(bios.lockBlock()).isEmpty();
    }

    @Test
    @DisplayName("승인하면 굽기 목표가 될 수 있고 마지막 전이의 사람과 시각이 남는다. 취소하면 미검증으로 돌아가고 그 전이가 남는다")
    void approveAndRevoke() {
        BoardBIOS bios = firmware(1L, board, "F32");

        bios.approve("root", AT);
        assertThat(bios.isApproved()).isTrue();
        assertThat(bios.isUsable()).isTrue();
        assertThat(bios.getApproval().getStatus().label()).isEqualTo("승인");
        assertThat(bios.getApproval().getChangedBy()).isEqualTo("root");
        assertThat(bios.getApproval().getChangedAt()).isEqualTo(AT);

        bios.revokeApproval("root2", AT.plusHours(1));
        assertThat(bios.isApproved()).isFalse();
        assertThat(bios.isUsable()).isFalse();
        assertThat(bios.getApproval().getChangedBy()).isEqualTo("root2");
        assertThat(bios.getApproval().getChangedAt()).isEqualTo(AT.plusHours(1));
    }

    @Test
    @DisplayName("승인된 펌웨어는 버전을 바꿀 수 없다. 이름과 설명은 바꿀 수 있고, 승인을 취소하면 버전도 바꿀 수 있다")
    void approvedVersionIsLocked() {
        BoardBIOS bios = approvedFirmware(1L, board, "F31");

        assertThat(bios.lockBlock()).contains("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.");
        assertThatThrownBy(() -> bios.update("이름", "F31a", "설명"))
                .isInstanceOf(ApprovedBiosLockedException.class)
                .hasMessage("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.");
        assertThat(bios.getVersion()).isEqualTo("F31");

        bios.update("새 이름", "F31", "새 설명");
        assertThat(bios.getName()).isEqualTo("새 이름");
        assertThat(bios.getDescription()).isEqualTo("새 설명");

        bios.revokeApproval("root", AT);
        bios.update("새 이름", "F31a", "새 설명");
        assertThat(bios.getVersion()).isEqualTo("F31a");
    }

    @Test
    @DisplayName("휴지통으로 보내거나 비활성으로 바꿔도 승인 상태는 그대로다. 굽기 목표에서만 빠진다")
    void approvalSurvivesLifecycle() {
        BoardBIOS bios = approvedFirmware(1L, board, "F31");

        bios.softDelete();

        assertThat(bios.isApproved()).isTrue();
        assertThat(bios.isUsable()).isFalse();
    }
}
