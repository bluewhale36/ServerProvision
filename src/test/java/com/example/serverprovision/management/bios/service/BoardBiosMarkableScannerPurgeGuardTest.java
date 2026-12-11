package com.example.serverprovision.management.bios.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.IllegalBiosStateException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * BIOS 행을 지우는 길 가운데 휴지통의 영구 삭제 밖의 둘(유령 기록 정리, 강제 정리)도 같은 가드를 거치는지 본다.
 * BIOS 세팅 템플릿이 쓰는 펌웨어를 이 길로 지우면 DB 의 외래 키가 거절해 500 이 됐을 자리다.
 */
@ExtendWith(MockitoExtension.class)
class BoardBiosMarkableScannerPurgeGuardTest {

    private static final String REASON =
            "이 BIOS 펌웨어를 참조하는 다음 항목이 남아 있어 영구 삭제할 수 없습니다: BIOS 세팅 템플릿 1 개.";

    @Mock BiosRepository biosRepository;
    @Mock BundleManifestService bundleManifestService;
    @Mock BiosLifecycleService biosLifecycleService;
    @Mock BiosPurgeGuard purgeGuard;

    @InjectMocks BoardBiosMarkableScanner scanner;

    /** 휴지통 표시만 있고 휴지통 경로도 원래 자리의 파일도 없는 행. 유령 기록이다. */
    private static BoardBIOS ghostBios() {
        BoardModel board = BoardModel.builder().id(2L).vendor(Vendor.GIGABYTE).modelName("MS04-CE0")
                .isEnabled(true).isDeleted(false).build();
        return BoardBIOS.builder().id(5L).boardModel(board).name("fw").version("F31")
                .treeRootPath("/nonexistent/s25-2/ghost").entrypointRelativePath("f.nsh")
                .manifestHash("h").isEnabled(true).isDeleted(true).build();
    }

    @Test
    @DisplayName("휴지통 화면에 줄 사유는 가드의 문장 그대로다")
    void purgeBlockReason_delegatesToGuard() {
        given(purgeGuard.reasonFor(5L)).willReturn(REASON);

        assertThat(scanner.purgeBlockReason(5L)).isEqualTo(REASON);
    }

    @Test
    @DisplayName("강제 정리: 템플릿이 쓰는 펌웨어는 409 로 거절하고 행을 지우지 않는다")
    void forcedClear_blockedWhenReferenced() {
        given(biosRepository.findById(5L)).willReturn(Optional.of(ghostBios()));
        willThrow(new IllegalBiosStateException(REASON)).given(purgeGuard).assertPurgeable(5L);

        assertThatThrownBy(() -> scanner.applyForcedClear(5L))
                .isInstanceOf(IllegalBiosStateException.class)
                .hasMessage(REASON);
        verify(biosRepository, never()).delete(any());
    }

    @Test
    @DisplayName("강제 정리: 참조가 없으면 행을 지운다")
    void forcedClear_deletesWhenFree() {
        BoardBIOS bios = ghostBios();
        given(biosRepository.findById(5L)).willReturn(Optional.of(bios));

        scanner.applyForcedClear(5L);

        verify(purgeGuard).assertPurgeable(5L);
        verify(biosRepository).delete(bios);
    }

    @Test
    @DisplayName("유령 기록 정리: 템플릿이 쓰는 펌웨어는 409 로 거절하고 행을 지우지 않는다")
    void ghostClear_blockedWhenReferenced() {
        given(biosRepository.findById(5L)).willReturn(Optional.of(ghostBios()));
        willThrow(new IllegalBiosStateException(REASON)).given(purgeGuard).assertPurgeable(5L);

        assertThatThrownBy(() -> scanner.applyGhostClear(5L))
                .isInstanceOf(IllegalBiosStateException.class)
                .hasMessage(REASON);
        verify(biosRepository, never()).delete(any());
    }
}
