package com.example.serverprovision.management.bios;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;

/** 굽기 목표의 술어. 순위 순 목록에서 휴지통이 아니고 활성이고 승인된 첫 펌웨어다. */
class BoardBiosCatalogTest {

    private final BoardModel board = board(5L, "MS04-CE0");

    private BoardBIOS approved(long id, String version, boolean enabled, boolean deleted) {
        BoardBIOS bios = BoardBIOS.builder().id(id).boardModel(board).name("BIOS " + version).version(version)
                .versionRank((int) id).isEnabled(enabled).isDeleted(deleted).build();
        bios.approve("root", AT);
        return bios;
    }

    @Test
    @DisplayName("새로 등록한 미검증 펌웨어가 1 위여도 건너뛰고 승인된 다음 순위를 고른다")
    void skipsUnverifiedTop() {
        BoardBIOS f32 = firmware(1L, board, "F32");
        BoardBIOS f31 = approvedFirmware(2L, board, "F31");
        BoardBIOS f30 = approvedFirmware(3L, board, "F30");

        assertThat(BoardBiosCatalog.latestUsable(List.of(f32, f31, f30))).containsSame(f31);
    }

    @Test
    @DisplayName("승인됐어도 비활성이거나 휴지통이면 굽기 목표가 아니다")
    void skipsDisabledAndTrashed() {
        BoardBIOS disabled = approved(1L, "F33", false, false);
        BoardBIOS trashed = approved(2L, "F32", true, true);
        BoardBIOS f31 = approvedFirmware(3L, board, "F31");

        assertThat(BoardBiosCatalog.latestUsable(List.of(disabled, trashed, f31))).containsSame(f31);
    }

    @Test
    @DisplayName("승인된 펌웨어가 없으면 굽기 목표가 없다(목록이 비었거나 모두 미검증)")
    void noneUsable() {
        assertThat(BoardBiosCatalog.latestUsable(List.of())).isEmpty();
        assertThat(BoardBiosCatalog.latestUsable(List.of(firmware(1L, board, "R25"), firmware(2L, board, "R24")))).isEmpty();
    }

    @Test
    @DisplayName("승인을 취소하면 다음 승인 펌웨어로 내려간다")
    void revokeFallsBack() {
        BoardBIOS f32 = approvedFirmware(1L, board, "F32");
        BoardBIOS f31 = approvedFirmware(2L, board, "F31");
        assertThat(BoardBiosCatalog.latestUsable(List.of(f32, f31))).containsSame(f32);

        f32.revokeApproval("root", AT);

        assertThat(BoardBiosCatalog.latestUsable(List.of(f32, f31))).containsSame(f31);
    }

    @Test
    @DisplayName("승인 뒤의 굽기 목표: 앞 순위에 굽을 수 있는 펌웨어가 없으면 승인하려는 펌웨어가 목표가 된다")
    void onceApproved_becomesTarget() {
        BoardBIOS f33 = firmware(1L, board, "F33");
        BoardBIOS f32 = firmware(2L, board, "F32");
        BoardBIOS f31 = approvedFirmware(3L, board, "F31");

        assertThat(BoardBiosCatalog.latestUsableOnceApproved(List.of(f33, f32, f31), f32)).containsSame(f32);
        assertThat(BoardBiosCatalog.latestUsableOnceApproved(List.of(f33, f32), f33)).containsSame(f33);
    }

    @Test
    @DisplayName("승인 뒤의 굽기 목표: 앞 순위에 굽을 수 있는 펌웨어가 있으면 바뀌지 않는다. 비활성 펌웨어는 승인해도 목표가 아니다")
    void onceApproved_keepsTarget() {
        BoardBIOS f33 = approvedFirmware(1L, board, "F33");
        BoardBIOS f32 = firmware(2L, board, "F32");
        BoardBIOS disabled = BoardBIOS.builder().id(4L).boardModel(board).name("BIOS F34").version("F34")
                .versionRank(0).isEnabled(false).isDeleted(false).build();

        assertThat(BoardBiosCatalog.latestUsableOnceApproved(List.of(f33, f32), f32)).containsSame(f33);
        assertThat(BoardBiosCatalog.latestUsableOnceApproved(List.of(disabled, f33), disabled)).containsSame(f33);
    }

    @Test
    @DisplayName("승인 취소 뒤의 굽기 목표: 다음 굽을 수 있는 펌웨어로 내려가고, 승인됐지만 비활성인 것만 남으면 없어진다")
    void withoutRevoked() {
        BoardBIOS f33 = approvedFirmware(1L, board, "F33");
        BoardBIOS f32 = firmware(2L, board, "F32");
        BoardBIOS f31 = approvedFirmware(3L, board, "F31");
        BoardBIOS disabled = approved(4L, "F30", false, false);

        assertThat(BoardBiosCatalog.latestUsableWithout(List.of(f33, f32, f31), f33)).containsSame(f31);
        assertThat(BoardBiosCatalog.latestUsableWithout(List.of(f33, f32, disabled), f33)).isEmpty();
    }
}
