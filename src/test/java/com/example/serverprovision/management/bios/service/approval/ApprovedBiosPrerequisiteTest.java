package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 메인보드 지원 승인의 전제. 그 보드에 승인된 BIOS 펌웨어가 하나 이상 있어야 한다. */
class ApprovedBiosPrerequisiteTest {

    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final ApprovedBiosPrerequisite prerequisite = new ApprovedBiosPrerequisite(biosRepository);
    private final BoardModel board = board(5L, "MS03-CE0");

    @Test
    @DisplayName("승인된 펌웨어가 하나라도 있으면 전제를 채운다. 비활성이어도 승인된 것이면 된다")
    void satisfied() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalse(5L))
                .willReturn(List.of(firmware(1L, board, "R25"), approvedFirmware(2L, board, "R24")));

        assertThat(prerequisite.blockReason(board)).isEmpty();
    }

    @Test
    @DisplayName("펌웨어가 없거나 모두 미검증이면 사유를 낸다")
    void missing() {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalse(5L)).willReturn(List.of());
        assertThat(prerequisite.blockReason(board)).contains("승인된 BIOS 펌웨어가 있어야 지원으로 승인할 수 있습니다.");

        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalse(5L)).willReturn(List.of(firmware(1L, board, "R25")));
        assertThat(prerequisite.blockReason(board)).isPresent();
    }
}
