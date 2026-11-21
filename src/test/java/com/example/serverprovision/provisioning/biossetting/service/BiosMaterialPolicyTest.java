package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialBlock;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialConflictException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** S23-2-1 — 업로드 · 삭제 판정. 화면 disabled 사유와 서버 예외가 같은 상수에서 나온다. */
class BiosMaterialPolicyTest {

    @Test
    @DisplayName("권한: 관리자 이상만(최고 관리자는 관리자 행을 함께 가진다) · 일반 사용자는 NOT_ADMIN → 403")
    void manageBlock() {
        assertThat(BiosMaterialPolicy.manageBlock(Set.of(Role.ADMIN, Role.USER))).isEmpty();
        assertThat(BiosMaterialPolicy.manageBlock(Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER))).isEmpty();
        assertThat(BiosMaterialPolicy.manageBlock(Set.of(Role.USER))).contains(BiosMaterialBlock.NOT_ADMIN);
        assertThat(BiosMaterialBlock.NOT_ADMIN.message()).isEqualTo("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.");
        assertThat(BiosMaterialBlock.NOT_ADMIN.toException()).isInstanceOf(BoardAccessDeniedException.class);
    }

    @Test
    @DisplayName("업로드 충돌: 행 없음 · 업로드본은 통과(교체), 채집본은 CAPTURED_EXISTS → 409")
    void uploadConflict() {
        assertThat(BiosMaterialPolicy.uploadConflict(null)).isEmpty();
        assertThat(BiosMaterialPolicy.uploadConflict(BiosMaterialOrigin.UPLOADED)).isEmpty();
        assertThat(BiosMaterialPolicy.uploadConflict(BiosMaterialOrigin.CAPTURED)).contains(BiosMaterialBlock.CAPTURED_EXISTS);
        assertThat(BiosMaterialBlock.CAPTURED_EXISTS.toException())
                .isInstanceOf(BiosMaterialConflictException.class).hasMessage("BMC 에서 받은 자료가 이미 있습니다.");
    }

    @Test
    @DisplayName("삭제 충돌: 업로드본만 지울 수 있다 · 채집본은 \"BMC 에서 받은 자료는 지울 수 없습니다.\"")
    void deleteConflict() {
        assertThat(BiosMaterialPolicy.deleteConflict(BiosMaterialOrigin.UPLOADED)).isEmpty();
        assertThat(BiosMaterialPolicy.deleteConflict(BiosMaterialOrigin.CAPTURED))
                .contains(BiosMaterialBlock.CAPTURED_NOT_DELETABLE);
        assertThat(BiosMaterialBlock.CAPTURED_NOT_DELETABLE.message()).isEqualTo("BMC 에서 받은 자료는 지울 수 없습니다.");
    }

    @Test
    @DisplayName("출처 교체 규칙: 채집본은 무엇으로도 안 바뀌고, 업로드본은 채집 · 업로드 모두에게 바뀐다")
    void originReplacement() {
        assertThat(BiosMaterialOrigin.CAPTURED.replaceableBy(BiosMaterialOrigin.CAPTURED)).isFalse();
        assertThat(BiosMaterialOrigin.CAPTURED.replaceableBy(BiosMaterialOrigin.UPLOADED)).isFalse();
        assertThat(BiosMaterialOrigin.UPLOADED.replaceableBy(BiosMaterialOrigin.CAPTURED)).isTrue();
        assertThat(BiosMaterialOrigin.UPLOADED.replaceableBy(BiosMaterialOrigin.UPLOADED)).isTrue();
    }
}
