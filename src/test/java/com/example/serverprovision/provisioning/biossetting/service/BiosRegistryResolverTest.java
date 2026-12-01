package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.service.BiosSetupLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedRegistry;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedSetupData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * "이 보드의 BIOS 자료" 를 고르는 규칙. 편집 화면은 굽기 목표 펌웨어의 자료를 쓰고, 할당 판정은 그 할당이 끝났을 때의
 * 펌웨어를 알면 그 자료를, 모르면 굽기 목표 펌웨어의 자료를 쓴다. 다른 펌웨어의 자료로 대신하지 않는다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosRegistryResolverTest {

    @Mock BiosRegistrySnapshotRepository registryRepository;
    @Mock BiosSetupDataSnapshotRepository setupDataRepository;
    @Mock BiosRepository biosRepository;
    @Mock BiosSetupLoader loader;

    private final BoardModel board = board(5L, "MS04-CE0");
    private long nextRowId = 100;

    @BeforeEach
    void setUp() {
        given(loader.load(anyString(), any(), any())).willReturn(mock(BiosSetupMenu.class));
        firmwares();
    }

    private BiosRegistryResolver resolver() {
        return new BiosRegistryResolver(registryRepository, setupDataRepository, biosRepository, loader);
    }

    /** 순위 순 목록. 앞에 둔 것이 1 위다. */
    private void firmwares(BoardBIOS... ranked) {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(5L)).willReturn(List.of(ranked));
    }

    private void materialsOf(BoardBIOS bios) {
        registryOf(bios);
        menuOf(bios);
    }

    private void registryOf(BoardBIOS bios) {
        given(registryRepository.findByBoardBios_Id(bios.getId()))
                .willReturn(Optional.of(uploadedRegistry(nextRowId++, bios, "{}")));
        given(registryRepository.existsByBoardBios_Id(bios.getId())).willReturn(true);
    }

    private void menuOf(BoardBIOS bios) {
        given(setupDataRepository.findByBoardBios_Id(bios.getId()))
                .willReturn(Optional.of(uploadedSetupData(nextRowId++, bios)));
        given(setupDataRepository.existsByBoardBios_Id(bios.getId())).willReturn(true);
    }

    @Test
    @DisplayName("승인된 펌웨어가 없는 보드: 편집 화면을 열 수 없고 고르기는 404 예외다")
    void noApprovedFirmware_unavailable() {
        BoardBIOS unverified = firmware(1L, board, "R25");
        firmwares(unverified);
        materialsOf(unverified);

        assertThat(resolver().available(board)).isFalse();
        assertThat(resolver().find(board, Optional.empty())).isEmpty();
        assertThatThrownBy(() -> resolver().resolve(board))
                .isInstanceOf(BiosCatalogNotFoundException.class)
                .hasMessage("승인된 BIOS 펌웨어가 없는 보드입니다(MS04-CE0). BIOS 파일 관리 화면에서 펌웨어를 승인해야 합니다.");
    }

    @Test
    @DisplayName("굽기 목표 펌웨어의 자료를 쓴다. 배지는 그 펌웨어의 버전과 속성 JSON 의 출처다")
    void usableFirmwareMaterials() {
        BoardBIOS f31 = approvedFirmware(1L, board, "F31");
        firmwares(f31);
        materialsOf(f31);

        ResolvedBiosRegistry resolved = resolver().resolve(board);

        assertThat(resolver().available(board)).isTrue();
        assertThat(resolved.firmwareVersion()).isEqualTo(BiosVersion.of("F31"));
        assertThat(resolved.substituted()).isFalse();
        assertThat(resolved.label()).isEqualTo("F31, 2026-11-30 업로드");
    }

    @Test
    @DisplayName("미검증 펌웨어가 1 위여도 건너뛴다: 새로 등록한 F32 가 아니라 승인된 F31 의 자료를 쓴다")
    void unverifiedTopIsSkipped() {
        BoardBIOS f32 = firmware(1L, board, "F32");
        BoardBIOS f31 = approvedFirmware(2L, board, "F31");
        firmwares(f32, f31);
        materialsOf(f32);
        materialsOf(f31);

        assertThat(resolver().resolve(board).firmwareVersion()).isEqualTo(BiosVersion.of("F31"));
    }

    @Test
    @DisplayName("비활성인 승인 펌웨어는 굽기 목표가 아니다")
    void disabledOrTrashedApprovedIsSkipped() {
        BoardBIOS disabled = BoardBIOS.builder().id(1L).boardModel(board).name("BIOS F33").version("F33")
                .versionRank(1).isEnabled(false).isDeleted(false).build();
        disabled.approve("root", com.example.serverprovision.support.BiosMaterialFixtures.AT);
        BoardBIOS f31 = approvedFirmware(2L, board, "F31");
        firmwares(disabled, f31);
        materialsOf(disabled);
        materialsOf(f31);

        assertThat(resolver().resolve(board).firmwareVersion()).isEqualTo(BiosVersion.of("F31"));
    }

    @Test
    @DisplayName("굽기 목표 펌웨어의 자료 한 가지가 없으면 카드도 닫히고 고르기도 404 다(같은 판정)")
    void usableFirmwareMissingMaterial_unavailable() {
        BoardBIOS f31 = approvedFirmware(1L, board, "F31");
        firmwares(f31);
        registryOf(f31);
        given(setupDataRepository.findByBoardBios_Id(1L)).willReturn(Optional.empty());

        assertThat(resolver().available(board)).isFalse();
        assertThatThrownBy(() -> resolver().resolve(board)).isInstanceOf(BiosCatalogNotFoundException.class);
    }

    @Test
    @DisplayName("할당 판정: 판정 펌웨어 F30 을 알면 굽기 목표 F31 이 아니라 F30 의 자료로 대조한다")
    void expectedFirmwareWins() {
        BoardBIOS f31 = approvedFirmware(1L, board, "F31");
        BoardBIOS f30 = approvedFirmware(2L, board, "F30");
        firmwares(f31, f30);
        materialsOf(f31);
        materialsOf(f30);

        ResolvedBiosRegistry resolved = resolver().find(board, Optional.of(f30)).orElseThrow();

        assertThat(resolved.firmwareVersion()).isEqualTo(BiosVersion.of("F30"));
        assertThat(resolved.substituted()).isFalse();
        assertThat(resolved.reasonLabel()).isEqualTo("F30, 2026-11-30 업로드");
    }

    @Test
    @DisplayName("할당 판정: 판정 펌웨어를 모르면 굽기 목표 펌웨어로 대신하고 그 사실을 사유에 밝힌다")
    void unknownExpected_substitutesUsable() {
        BoardBIOS f31 = approvedFirmware(1L, board, "F31");
        firmwares(f31);
        materialsOf(f31);

        ResolvedBiosRegistry resolved = resolver().find(board, Optional.empty()).orElseThrow();

        assertThat(resolved.substituted()).isTrue();
        assertThat(resolved.reasonLabel()).isEqualTo("판정할 펌웨어를 알 수 없어 최신 승인 펌웨어 F31 기준");
    }

    @Test
    @DisplayName("할당 판정: 대조할 자료가 없으면 예외가 아니라 빈 값이다(판정 펌웨어도 굽기 목표도 없음, 판정 펌웨어의 자료 없음)")
    void nothingToCompare_isEmpty() {
        assertThat(resolver().find(board, Optional.empty())).isEmpty();

        BoardBIOS f30 = approvedFirmware(2L, board, "F30");
        registryOf(f30);
        assertThat(resolver().find(board, Optional.of(f30))).isEmpty();
    }
}
