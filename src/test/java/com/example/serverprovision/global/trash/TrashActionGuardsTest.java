package com.example.serverprovision.global.trash;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.config.BiosTrashActionGuard;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.board.config.BoardTrashActionGuard;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 휴지통 화면의 등급 판정. 가드를 끼운 자원 종류만 막고, 행의 사유와 요청의 예외가 같은 문장이다. */
class TrashActionGuardsTest {

    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);
    private static final Set<Role> USER = Set.of(Role.USER);

    private final TrashActionGuards guards =
            new TrashActionGuards(List.of(new BiosTrashActionGuard(), new BoardTrashActionGuard()));

    @Test
    @DisplayName("BIOS 펌웨어와 메인보드는 관리자 이상만 다룬다. 사용자 등급에는 사유가 있고 요청은 403 예외다")
    void guardedTypes() {
        assertThat(guards.blockReason(ResourceType.BIOS_BUNDLE, ADMIN)).isEmpty();
        assertThat(guards.blockReason(ResourceType.BIOS_BUNDLE, USER))
                .contains("BIOS 펌웨어는 관리자만 등록하거나 바꿀 수 있습니다.");
        assertThat(guards.blockReason(ResourceType.BOARD_MODEL, USER))
                .contains("메인보드는 관리자만 등록하거나 바꿀 수 있습니다.");

        assertThatCode(() -> guards.assertAllowed(ResourceType.BIOS_BUNDLE, ADMIN)).doesNotThrowAnyException();
        assertThatThrownBy(() -> guards.assertAllowed(ResourceType.BIOS_BUNDLE, USER))
                .isInstanceOf(BiosAccessDeniedException.class)
                .hasMessage("BIOS 펌웨어는 관리자만 등록하거나 바꿀 수 있습니다.");
        assertThatThrownBy(() -> guards.assertAllowed(ResourceType.BOARD_MODEL, USER))
                .isInstanceOf(BoardAccessDeniedException.class);
    }

    @Test
    @DisplayName("가드를 끼우지 않은 자원 종류는 누구나 다룬다(BMC 펌웨어, OS ISO 등은 종전대로)")
    void unguardedTypes() {
        for (ResourceType type : new ResourceType[]{ResourceType.BMC_FIRMWARE, ResourceType.OS_ISO,
                ResourceType.SUBPROGRAM, ResourceType.OS_IMAGE, ResourceType.RAID_CARD}) {
            assertThat(guards.blockReason(type, USER)).isEmpty();
            assertThatCode(() -> guards.assertAllowed(type, USER)).doesNotThrowAnyException();
        }
    }
}
