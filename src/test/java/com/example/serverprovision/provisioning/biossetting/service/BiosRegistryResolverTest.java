package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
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

import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedRegistry;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedSetupData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * BIOS 펌웨어의 자료를 여는 규칙. 템플릿 화면은 고른 펌웨어의 자료를 그대로 쓰고 다른 펌웨어의 자료로 대신하지 않는다.
 * 할당 판정만, 그 할당이 끝났을 때의 펌웨어를 모르면 굽기 목표 펌웨어의 자료로 대신한다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosRegistryResolverTest {

    @Mock BiosRegistrySnapshotRepository registryRepository;
    @Mock BiosSetupDataSnapshotRepository setupDataRepository;
    @Mock BiosSetupLoader loader;

    private final BoardModel board = board(5L, "MS04-CE0");
    private long nextRowId = 100;

    @BeforeEach
    void setUp() {
        given(loader.load(anyString(), any(), any())).willReturn(mock(BiosSetupMenu.class));
    }

    private BiosRegistryResolver resolver() {
        return new BiosRegistryResolver(registryRepository, setupDataRepository, loader);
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
    @DisplayName("고른 펌웨어의 자료를 연다. 굽기 목표가 F31 이어도 F30 을 고르면 F30 의 자료다")
    void resolvesTheGivenFirmware() {
        BoardBIOS f31 = approvedFirmware(1L, board, "F31");
        BoardBIOS f30 = approvedFirmware(2L, board, "F30");
        materialsOf(f31);
        materialsOf(f30);

        ResolvedBiosRegistry resolved = resolver().resolve(f30);

        assertThat(resolved.firmwareVersion()).isEqualTo(BiosVersion.of("F30"));
        assertThat(resolved.registryOriginBadge()).isEqualTo("2026-11-30 업로드");
        assertThat(resolver().hasMaterials(f30)).isTrue();
    }

    @Test
    @DisplayName("자료 한 가지가 없으면 열 수 없다. 있는지 묻는 판정은 false, 여는 쪽은 404 예외다")
    void missingMaterial_cannotResolve() {
        BoardBIOS f31 = approvedFirmware(1L, board, "F31");
        registryOf(f31);
        given(setupDataRepository.findByBoardBios_Id(1L)).willReturn(Optional.empty());

        assertThat(resolver().hasMaterials(f31)).isFalse();
        assertThat(resolver().materialsOf(f31)).isEmpty();
        assertThatThrownBy(() -> resolver().resolve(f31))
                .isInstanceOf(BiosCatalogNotFoundException.class)
                .hasMessage("BIOS 자료가 없는 펌웨어는 고를 수 없습니다.");
    }
}
