package com.example.serverprovision.provisioning.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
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
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;

/** DB 의 속성 JSON 행과 메뉴 XML 행(UTF-16LE BOM)으로 메뉴를 만들고, 두 행의 id 로 캐시한다. */
class BiosSetupLoaderTest {

    private final BiosSetupLoader loader = new BiosSetupLoader(new BiosRegistryParser(), new BiosSetupDataParser());
    private final BoardBIOS bios = firmware(7L, board(5L, "MD72-HB3"), "F44");

    @Test
    @DisplayName("UTF-16LE BOM 메뉴 XML 과 속성 JSON 을 결합해 메뉴를 만든다. 허용값은 속성 JSON 행의 것이다")
    void parsesUtf16SetupDataWithRegistry() {
        BiosRegistrySnapshot registry = capturedRegistry(1L, bios, registryJson("Disable", "Enable"));
        BiosSetupDataSnapshot setupData = uploadedSetupData(2L, bios);

        BiosSetupMenu menu = loader.load("MD72-HB3", registry, setupData);

        assertThat(menu.menuBar()).hasSize(1);
        assertThat(menu.registry().get(BiosAttributeName.of("Whitley0000")).defaultValue()).isEqualTo("Disable");
    }

    @Test
    @DisplayName("캐시 키는 두 행의 id 다. 같은 행이면 같은 메뉴, 업로드로 바뀐 행이면 다시 읽는다")
    void cachesByRowIds() {
        BiosSetupDataSnapshot setupData = uploadedSetupData(2L, bios);
        BiosSetupMenu first = loader.load("MD72-HB3", capturedRegistry(1L, bios, registryJson("Disable", "Enable")), setupData);
        BiosSetupMenu again = loader.load("MD72-HB3", capturedRegistry(1L, bios, registryJson("Other")), setupData);
        BiosSetupMenu replaced = loader.load("MD72-HB3", capturedRegistry(3L, bios, registryJson("Other")), setupData);

        assertThat(again).isSameAs(first);
        assertThat(replaced).isNotSameAs(first);
        assertThat(replaced.registry().get(BiosAttributeName.of("Whitley0000")).defaultValue()).isEqualTo("Other");
    }

    @Test
    @DisplayName("저장된 속성 JSON 이 깨져 있으면 도메인 예외로 감싼다")
    void brokenRegistry_wrapsAsLoadFailure() {
        BiosRegistrySnapshot broken = capturedRegistry(9L, bios, "{not json");
        assertThatThrownBy(() -> loader.load("MD72-HB3", broken, uploadedSetupData(2L, bios)))
                .isInstanceOf(BiosResourceLoadException.class);
    }
}
