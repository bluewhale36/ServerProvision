package com.example.serverprovision.global.security.springsecurity.authorization;

import com.example.serverprovision.execution.asset.enums.SystemAssetAction;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftAction;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.board.enums.BoardAction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** 등급 판정의 공통 구현. 도메인의 동작 enum 넷이 같은 판정을 쓴다는 것과 판정의 경계를 고정한다. */
class RoleGatedActionTest {

    private static final Set<Role> SUPER_ADMIN = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);
    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);
    private static final Set<Role> USER = Set.of(Role.USER);

    private static List<RoleGatedAction> everyAction() {
        return Stream.of(BiosAction.values(), BoardAction.values(), DriftAction.values(), SystemAssetAction.values())
                .<RoleGatedAction>flatMap(Arrays::stream)
                .toList();
    }

    @Test
    @DisplayName("최소 등급이 들어 있으면 할 수 있고 사유가 없다. 모자라면 사유가 그 동작의 거절 문구다")
    void allowsWhenMinRoleHeld() {
        assertThat(BoardAction.EDIT.allows(ADMIN)).isTrue();
        assertThat(BoardAction.EDIT.blockReason(ADMIN)).isEmpty();
        assertThat(BoardAction.EDIT.allows(USER)).isFalse();
        assertThat(BoardAction.EDIT.blockReason(USER)).contains(BoardAction.EDIT.deniedMessage());
    }

    @Test
    @DisplayName("권한이 없거나(null) 비어 있으면 모든 동작이 막힌다")
    void nullOrEmptyRolesDenied() {
        for (RoleGatedAction action : everyAction()) {
            assertThat(action.allows(null)).as("%s null", action).isFalse();
            assertThat(action.blockReason(Set.of())).as("%s 빈 권한", action).contains(action.deniedMessage());
        }
    }

    @Test
    @DisplayName("회귀: 옮기기 전과 같은 판정. 최고 관리자는 넷 모두 통과하고, 관리자는 최고 관리자 전용만 막힌다")
    void sameDecisionAsBeforeTheMove() {
        for (RoleGatedAction action : everyAction()) {
            assertThat(action.allows(SUPER_ADMIN)).as("%s 최고 관리자", action).isTrue();
            assertThat(action.allows(ADMIN)).as("%s 관리자", action).isEqualTo(action.minRole() != Role.SUPER_ADMIN);
            assertThat(action.allows(USER)).as("%s 사용자", action).isEqualTo(action.minRole() == Role.USER);
        }
    }

    @Test
    @DisplayName("시스템 자산의 봉인과 교체는 최고 관리자만 한다")
    void systemAssetActionsAreSuperAdminOnly() {
        assertThat(SystemAssetAction.SEAL.blockReason(ADMIN)).contains("무결성 봉인은 최고 관리자만 할 수 있습니다.");
        assertThat(SystemAssetAction.REPLACE.blockReason(ADMIN)).contains("진단 자산의 교체와 되돌리기는 최고 관리자만 할 수 있습니다.");
        assertThat(SystemAssetAction.SEAL.blockReason(SUPER_ADMIN)).isEmpty();
        assertThat(SystemAssetAction.REPLACE.blockReason(SUPER_ADMIN)).isEmpty();
    }

    @Test
    @DisplayName("경로 가드용 거절: 등급이 모자랄 때만 도메인이 준 예외를 만든다")
    void denialBuildsTheDomainExceptionOnlyWhenBlocked() {
        IllegalStateException denied = new IllegalStateException("거절");

        assertThat(SystemAssetAction.SEAL.denial(ADMIN, () -> denied)).containsSame(denied);
        assertThat(SystemAssetAction.SEAL.denial(null, () -> denied)).containsSame(denied);
        assertThat(SystemAssetAction.SEAL.denial(SUPER_ADMIN, () -> { throw new AssertionError("통과할 때는 예외를 만들지 않는다"); })).isEmpty();
    }
}
