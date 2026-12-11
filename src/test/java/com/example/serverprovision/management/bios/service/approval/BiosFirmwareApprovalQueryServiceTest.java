package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.dto.response.BiosFirmwareApprovalResponse;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 셋째 칸 '승인 상태' 필드의 응답과 수정 화면의 버전 잠금. 사유는 서버 가드와 같은 정책에서 나온다. */
class BiosFirmwareApprovalQueryServiceTest {

    private static final Set<Role> SUPER = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);
    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);

    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosMaterialPresence materials = mock(BiosMaterialPresence.class);
    private final BiosFirmwareApprovalQueryService service =
            new BiosFirmwareApprovalQueryService(biosRepository, new BiosFirmwareApprovalPolicy(materials,
                    org.mockito.Mockito.mock(com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe.class)));

    private final BoardModel board = board(5L, "MS04-CE0");
    private final BoardBIOS unverified = firmware(7L, board, "F32");
    private final BoardBIOS approved = approvedFirmware(8L, board, "F31");

    @Test
    @DisplayName("최고 관리자: 미검증 펌웨어는 자료가 모자란 사유로 막히고, 승인된 펌웨어는 승인 취소를 누를 수 있다")
    void superAdmin() {
        given(biosRepository.findAllById(List.of(7L, 8L))).willReturn(List.of(unverified, approved));
        given(materials.hasBoth(7L)).willReturn(false);

        Map<Long, BiosFirmwareApprovalResponse> rows = service.forFirmwares(List.of(7L, 8L), SUPER);

        BiosFirmwareApprovalResponse pending = rows.get(7L);
        assertThat(pending.statusLabel()).isEqualTo("미검증");
        assertThat(pending.approved()).isFalse();
        assertThat(pending.changedAt()).isNull();
        assertThat(pending.canAct()).isFalse();
        assertThat(pending.actionBlockReason()).isEqualTo("속성 JSON 과 메뉴 XML 이 모두 있어야 승인할 수 있습니다.");

        BiosFirmwareApprovalResponse done = rows.get(8L);
        assertThat(done.statusLabel()).isEqualTo("승인");
        assertThat(done.approved()).isTrue();
        assertThat(done.changedAt()).isEqualTo("2026-11-30 10:00");
        assertThat(done.changedBy()).isEqualTo("root");
        assertThat(done.canAct()).isTrue();
    }

    @Test
    @DisplayName("관리자 등급: 어느 펌웨어든 등급 사유로 막힌다. 휴지통 펌웨어도 행은 만든다")
    void admin_blockedByRole() {
        BoardBIOS trashed = approvedFirmware(9L, board, "F30");
        trashed.softDelete();
        given(biosRepository.findAllById(List.of(7L, 9L))).willReturn(List.of(unverified, trashed));

        Map<Long, BiosFirmwareApprovalResponse> rows = service.forFirmwares(List.of(7L, 9L), ADMIN);

        assertThat(rows).containsOnlyKeys(7L, 9L);
        assertThat(rows.get(7L).actionBlockReason()).isEqualTo("승인은 최고 관리자만 할 수 있습니다.");
        assertThat(rows.get(9L).approved()).isTrue();
        assertThat(rows.get(9L).actionBlockReason()).isEqualTo("승인은 최고 관리자만 할 수 있습니다.");
    }

    @Test
    @DisplayName("수정 화면의 버전 잠금: 승인된 펌웨어만 사유가 있다. 다른 보드의 펌웨어는 404 다")
    void versionLockReason() {
        given(biosRepository.findByIdAndBoardModel_Id(7L, 5L)).willReturn(Optional.of(unverified));
        given(biosRepository.findByIdAndBoardModel_Id(8L, 5L)).willReturn(Optional.of(approved));
        given(biosRepository.findByIdAndBoardModel_Id(8L, 6L)).willReturn(Optional.empty());

        assertThat(service.versionLockReason(5L, 7L)).isEmpty();
        assertThat(service.versionLockReason(5L, 8L)).contains("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.");
        assertThatThrownBy(() -> service.versionLockReason(6L, 8L)).isInstanceOf(BiosNotFoundException.class);
    }
}
