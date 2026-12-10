package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.ApprovedBiosLockedException;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialBlock;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialConflictException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;

/** 자료를 올리고 지우는 판정. 화면의 비활성 사유와 서버 예외가 같은 상수에서 나온다. */
class BiosMaterialPolicyTest {

    private final BoardBIOS unverified = firmware(7L, board(5L, "MS04-CE0"), "F31");
    private final BoardBIOS approved = approvedFirmware(8L, board(5L, "MS04-CE0"), "F30");

    @Test
    @DisplayName("권한: 관리자 이상만 할 수 있다. 사용자 등급은 403 이고 문구는 화면 사유와 같다")
    void manageBlock() {
        assertThat(BiosMaterialPolicy.manageBlock(Set.of(Role.ADMIN, Role.USER))).isEmpty();
        assertThat(BiosMaterialPolicy.manageBlock(Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER))).isEmpty();
        assertThat(BiosMaterialPolicy.manageBlock(Set.of(Role.USER))).contains(BiosMaterialBlock.NOT_ADMIN);
        assertThat(BiosMaterialBlock.NOT_ADMIN.message()).isEqualTo("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.");
        assertThat(BiosMaterialBlock.NOT_ADMIN.toException())
                .isInstanceOf(BiosAccessDeniedException.class).hasMessage(BiosMaterialBlock.NOT_ADMIN.message());
    }

    @Test
    @DisplayName("올리기: 행이 없거나 올린 것, 넘긴 것이면 통과한다. BMC 에서 받은 것이 있으면 409 다")
    void uploadConflict() {
        assertThat(BiosMaterialPolicy.uploadConflict(unverified, null)).isEmpty();
        assertThat(BiosMaterialPolicy.uploadConflict(unverified, BiosMaterialOrigin.UPLOADED)).isEmpty();
        assertThat(BiosMaterialPolicy.uploadConflict(unverified, BiosMaterialOrigin.TRANSFERRED)).isEmpty();
        assertThat(BiosMaterialPolicy.uploadConflict(unverified, BiosMaterialOrigin.CAPTURED))
                .contains(BiosMaterialBlock.CAPTURED_EXISTS);
        assertThat(BiosMaterialBlock.CAPTURED_EXISTS.toException())
                .isInstanceOf(BiosMaterialConflictException.class).hasMessage("BMC 에서 받은 자료가 이미 있습니다.");
    }

    @Test
    @DisplayName("지우기: 올린 것과 넘긴 것은 지울 수 있다. BMC 에서 받은 것은 409 다")
    void deleteConflict() {
        assertThat(BiosMaterialPolicy.deleteConflict(unverified, BiosMaterialOrigin.UPLOADED)).isEmpty();
        assertThat(BiosMaterialPolicy.deleteConflict(unverified, BiosMaterialOrigin.TRANSFERRED)).isEmpty();
        assertThat(BiosMaterialPolicy.deleteConflict(unverified, BiosMaterialOrigin.CAPTURED))
                .contains(BiosMaterialBlock.CAPTURED_NOT_DELETABLE);
        assertThat(BiosMaterialBlock.CAPTURED_NOT_DELETABLE.message()).isEqualTo("BMC 에서 받은 자료는 지울 수 없습니다.");
    }

    @Test
    @DisplayName("승인 잠금: 승인된 펌웨어는 자료를 바꾸거나 지울 수 없다. 출처보다 잠금이 먼저다")
    void approvedLocked() {
        assertThat(BiosMaterialPolicy.uploadConflict(approved, null)).contains(BiosMaterialBlock.APPROVED_LOCKED);
        assertThat(BiosMaterialPolicy.uploadConflict(approved, BiosMaterialOrigin.CAPTURED))
                .contains(BiosMaterialBlock.APPROVED_LOCKED);
        assertThat(BiosMaterialPolicy.deleteConflict(approved, BiosMaterialOrigin.UPLOADED))
                .contains(BiosMaterialBlock.APPROVED_LOCKED);
        assertThat(BiosMaterialBlock.APPROVED_LOCKED.toException())
                .isInstanceOf(ApprovedBiosLockedException.class)
                .hasMessage("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.");
    }

    @Test
    @DisplayName("출처: BMC 에서 받은 것은 무엇으로도 안 바뀐다. 배지는 받은 날과 출처, 넘긴 것은 날짜 없이 쓴다")
    void originReplacementAndBadge() {
        assertThat(BiosMaterialOrigin.CAPTURED.replaceableBy(BiosMaterialOrigin.UPLOADED)).isFalse();
        assertThat(BiosMaterialOrigin.UPLOADED.replaceableBy(BiosMaterialOrigin.UPLOADED)).isTrue();
        assertThat(BiosMaterialOrigin.TRANSFERRED.replaceableBy(BiosMaterialOrigin.UPLOADED)).isTrue();
        assertThat(BiosMaterialOrigin.CAPTURED.badge(AT, "10.0.0.15")).isEqualTo("2026-11-30 채집, 10.0.0.15");
        assertThat(BiosMaterialOrigin.UPLOADED.badge(AT, null)).isEqualTo("2026-11-30 업로드");
        assertThat(BiosMaterialOrigin.TRANSFERRED.badge(AT, null)).isEqualTo("배포 이관");
    }

    @Test
    @DisplayName("올리기 버튼: 두 종류가 모두 막힐 때만 막는다. 자료 둘이 BMC 에서 받은 것이거나 승인된 펌웨어일 때다")
    void uploadConflictForEveryKind() {
        assertThat(BiosMaterialPolicy.uploadConflictForEveryKind(unverified, null, null)).isEmpty();
        assertThat(BiosMaterialPolicy.uploadConflictForEveryKind(unverified,
                BiosMaterialOrigin.CAPTURED, null)).isEmpty();
        assertThat(BiosMaterialPolicy.uploadConflictForEveryKind(unverified,
                BiosMaterialOrigin.CAPTURED, BiosMaterialOrigin.UPLOADED)).isEmpty();
        assertThat(BiosMaterialPolicy.uploadConflictForEveryKind(unverified,
                BiosMaterialOrigin.CAPTURED, BiosMaterialOrigin.CAPTURED)).contains(BiosMaterialBlock.CAPTURED_EXISTS);
        assertThat(BiosMaterialPolicy.uploadConflictForEveryKind(approved, null, null))
                .contains(BiosMaterialBlock.APPROVED_LOCKED);
    }
}
