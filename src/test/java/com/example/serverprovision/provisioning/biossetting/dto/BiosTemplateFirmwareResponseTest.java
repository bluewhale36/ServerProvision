package com.example.serverprovision.provisioning.biossetting.dto;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse.Badge;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;

/** 템플릿 화면이 BIOS 펌웨어 곁에 붙이는 표지. 문구와 배지 클래스를 서버가 정한다. */
class BiosTemplateFirmwareResponseTest {

    private final BoardModel board = board(1L, "MS74-HB0");

    private static BoardBIOS approved(long id, BoardModel board, String version, boolean enabled, boolean deprecated,
                                      boolean deleted) {
        BoardBIOS firmware = BoardBIOS.builder().id(id).boardModel(board).name("BIOS " + version).version(version)
                .versionRank((int) id).isEnabled(enabled).isDeprecated(deprecated).isDeleted(deleted).build();
        firmware.approve("root", AT);
        return firmware;
    }

    @Test
    @DisplayName("승인되고 활성인 펌웨어는 표지가 없다. 굽기 목표면 '최신' 하나가 붙는다")
    void plainAndLatest() {
        BoardBIOS f33 = approvedFirmware(31L, board, "F33");

        assertThat(BiosTemplateFirmwareResponse.of(f33, false).badges()).isEmpty();
        assertThat(BiosTemplateFirmwareResponse.of(f33, true).badges()).containsExactly(new Badge("최신", "n-badge-blue"));
        assertThat(BiosTemplateFirmwareResponse.of(f33, true).version()).isEqualTo("F33");
        assertThat(BiosTemplateFirmwareResponse.of(f33, true).biosId()).isEqualTo(31L);
    }

    @Test
    @DisplayName("미검증, 비활성, 사용 중단은 저마다 표지가 붙고 한 펌웨어에 여럿이 함께 붙을 수 있다")
    void stateBadges() {
        assertThat(BiosTemplateFirmwareResponse.of(firmware(32L, board, "F34"), false).badges())
                .containsExactly(new Badge("미검증", "n-badge-gray"));
        assertThat(BiosTemplateFirmwareResponse.of(approved(33L, board, "F32", false, true, false), false).badges())
                .containsExactly(new Badge("비활성", "n-badge-off"), new Badge("사용 중단", "n-badge-yellow"));
    }

    @Test
    @DisplayName("휴지통의 펌웨어는 '삭제' 만 붙는다. 그 밖의 상태 표지는 붙이지 않는다")
    void deletedOnly() {
        BoardBIOS trashedUnverified = BoardBIOS.builder().id(34L).boardModel(board).name("BIOS R25").version("R25")
                .versionRank(4).isEnabled(false).isDeprecated(true).isDeleted(true).build();

        assertThat(BiosTemplateFirmwareResponse.of(trashedUnverified, false).badges())
                .containsExactly(new Badge("삭제", "n-badge-gray"));
    }
}
