package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** S23-2-3 — 지원 승인 전제: 편집기를 열 수 있는 BIOS 자료가 있는가. 판정은 편집기와 같은 {@code BiosRegistryResolver.available}. */
class BiosMaterialsPrerequisiteTest {

    private final BiosRegistryResolver resolver = mock(BiosRegistryResolver.class);
    private final BiosMaterialsPrerequisite prerequisite = new BiosMaterialsPrerequisite(resolver);
    private final BoardModel board = mock(BoardModel.class);

    @Test
    @DisplayName("자료가 있으면 빈 값, 없으면 승인 막힘 사유")
    void blockReason() {
        given(resolver.available(board)).willReturn(true);
        assertThat(prerequisite.blockReason(board)).isEmpty();
        given(resolver.available(board)).willReturn(false);
        assertThat(prerequisite.blockReason(board)).contains("BIOS 레지스트리와 메뉴 자료가 있어야 지원으로 승인할 수 있습니다.");
    }
}
