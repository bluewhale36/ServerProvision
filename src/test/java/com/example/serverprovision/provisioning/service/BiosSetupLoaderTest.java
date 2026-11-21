package com.example.serverprovision.provisioning.service;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.example.serverprovision.support.BiosMaterialFixtures.capturedRegistry;
import static com.example.serverprovision.support.BiosMaterialFixtures.registryJson;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedSetupData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** S23-2-1 — DB 의 레지스트리 행 + SetupData 행(UTF-16LE BOM)으로 메뉴를 만들고, 두 행의 id 로 캐시한다. */
class BiosSetupLoaderTest {

    private final BiosSetupLoader loader = new BiosSetupLoader(new BiosRegistryParser(), new BiosSetupDataParser());
    private final BoardModel board = mock(BoardModel.class);

    @Test
    @DisplayName("UTF-16LE BOM SetupData 와 레지스트리를 결합해 메뉴를 만든다 — 허용값은 레지스트리 행의 것")
    void parsesUtf16SetupDataWithRegistry() {
        BiosRegistrySnapshot registry = capturedRegistry(1L, board, "F44", registryJson("Disable", "Enable"));
        BiosSetupDataSnapshot setupData = uploadedSetupData(2L, board, "F44");

        BiosSetupMenu menu = loader.load("MD72-HB3", registry, setupData);

        assertThat(menu.menuBar()).hasSize(1);
        assertThat(menu.registry().get(BiosAttributeName.of("Whitley0000")).defaultValue()).isEqualTo("Disable");
    }

    @Test
    @DisplayName("캐시 키 = 두 행의 id — 같은 행이면 같은 메뉴, 업로드로 바뀐 행(새 id)이면 다시 읽는다")
    void cachesByRowIds() {
        BiosSetupDataSnapshot setupData = uploadedSetupData(2L, board, "F44");
        BiosSetupMenu first = loader.load("MD72-HB3", capturedRegistry(1L, board, "F44", registryJson("Disable", "Enable")), setupData);
        BiosSetupMenu again = loader.load("MD72-HB3", capturedRegistry(1L, board, "F44", registryJson("Other")), setupData);
        BiosSetupMenu replaced = loader.load("MD72-HB3", capturedRegistry(3L, board, "F44", registryJson("Other")), setupData);

        assertThat(again).isSameAs(first);
        assertThat(replaced).isNotSameAs(first);
        assertThat(replaced.registry().get(BiosAttributeName.of("Whitley0000")).defaultValue()).isEqualTo("Other");
    }

    @Test
    @DisplayName("저장된 레지스트리가 깨져 있으면 도메인 예외로 감싼다")
    void brokenRegistry_wrapsAsLoadFailure() {
        BiosRegistrySnapshot broken = capturedRegistry(9L, board, "F44", "{not json");
        assertThatThrownBy(() -> loader.load("MD72-HB3", broken, uploadedSetupData(2L, board, "F44")))
                .isInstanceOf(BiosResourceLoadException.class);
    }
}
