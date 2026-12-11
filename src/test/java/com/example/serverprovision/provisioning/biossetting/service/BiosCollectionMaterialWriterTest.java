package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.CollectedMaterials;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.NeedsReview;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.Rejected;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.Stored;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialCapture;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialStore;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.registryJson;
import static com.example.serverprovision.support.BiosMaterialFixtures.setupDataUtf16;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedRegistry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 수집이 받은 자료 둘의 저장. 둘을 실제 파서로 읽어 본 뒤에만 저장하고, 걸리면 아무것도 바꾸지 않고 까닭을 돌려준다.
 * 파서는 실물을 쓴다. 올릴 때와 같은 검사를 지나는지가 이 테스트가 고정하는 것이다.
 */
class BiosCollectionMaterialWriterTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 8, 9, 0);
    private static final IpAddressVO BMC = IpAddressVO.of("10.10.0.51");
    private static final UUID SERVER = UUID.randomUUID();

    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosRegistrySnapshotRepository registryRepository = mock(BiosRegistrySnapshotRepository.class);
    private final BiosMaterialStore registryStore = mock(BiosMaterialStore.class);
    private final BiosMaterialStore setupDataStore = mock(BiosMaterialStore.class);
    private BiosCollectionMaterialWriter writer;

    private final BoardBIOS bios = firmware(47L, board(5L, "MS73-HB1"), "F47");
    private final BoardBIOS approved = approvedFirmware(9L, board(5L, "MS73-HB1"), "F46");

    @BeforeEach
    void setUp() {
        given(registryStore.kind()).willReturn(BiosMaterialKind.REGISTRY);
        given(setupDataStore.kind()).willReturn(BiosMaterialKind.SETUP_DATA);
        writer = new BiosCollectionMaterialWriter(biosRepository, registryRepository, new BiosRegistryParser(),
                new BiosSetupDataParser(), List.of(registryStore, setupDataStore));
        given(biosRepository.findById(47L)).willReturn(Optional.of(bios));
        given(biosRepository.findById(9L)).willReturn(Optional.of(approved));
    }

    private static CollectedMaterials materials(String registryJson, byte[] setupData) {
        return new CollectedMaterials(registryJson, setupData, AT, BMC, SERVER);
    }

    private void approvedRegistryIs(String json) {
        given(registryRepository.findByBoardBios_Id(9L)).willReturn(Optional.of(uploadedRegistry(71L, approved, json)));
    }

    @Test
    @DisplayName("둘 다 읽히면 속성 JSON, 메뉴 XML 순으로 채집 자료를 넣는다. 항목 수, 받은 때, BMC 주소, 서버를 함께 넘긴다")
    void storesBoth() {
        String json = registryJson("Enabled", "Disabled");
        byte[] xml = setupDataUtf16();

        assertThat(writer.store(47L, materials(json, xml))).isEqualTo(new Stored());

        ArgumentCaptor<BiosMaterialCapture> registry = ArgumentCaptor.forClass(BiosMaterialCapture.class);
        ArgumentCaptor<BiosMaterialCapture> setupData = ArgumentCaptor.forClass(BiosMaterialCapture.class);
        var order = inOrder(registryStore, setupDataStore);
        order.verify(registryStore).putCapture(org.mockito.ArgumentMatchers.eq(bios), registry.capture());
        order.verify(setupDataStore).putCapture(org.mockito.ArgumentMatchers.eq(bios), setupData.capture());
        assertThat(new String(registry.getValue().content(), StandardCharsets.UTF_8)).isEqualTo(json);
        assertThat(registry.getValue().itemCount()).isEqualTo(1);
        assertThat(registry.getValue().capturedAt()).isEqualTo(AT);
        assertThat(registry.getValue().bmcIp()).isEqualTo(BMC);
        assertThat(registry.getValue().guestServerId()).isEqualTo(SERVER);
        assertThat(setupData.getValue().content()).isEqualTo(xml);
        assertThat(setupData.getValue().itemCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("메뉴 XML 을 읽지 못하면 속성 JSON 도 넣지 않는다. 출처가 섞인 짝을 남기지 않는다")
    void unreadableSetupData_storesNothing() {
        assertThat(writer.store(47L, materials(registryJson("Enabled"), "not xml".getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(new Rejected(BiosCollectionMaterialWriter.SETUP_DATA_UNREADABLE));
        verify(registryStore, never()).putCapture(any(), any());
        verify(setupDataStore, never()).putCapture(any(), any());
    }

    @Test
    @DisplayName("속성 JSON 을 읽지 못하거나 속성이 없으면 저장하지 않는다")
    void unreadableRegistry_storesNothing() {
        assertThat(writer.store(47L, materials("{broken", setupDataUtf16())))
                .isEqualTo(new Rejected(BiosCollectionMaterialWriter.REGISTRY_UNREADABLE));
        assertThat(writer.store(47L, materials("{\"RegistryEntries\":{\"Attributes\":[]}}", setupDataUtf16())))
                .isEqualTo(new Rejected(BiosCollectionMaterialWriter.REGISTRY_UNREADABLE));
        verify(registryStore, never()).putCapture(any(), any());
        verify(setupDataStore, never()).putCapture(any(), any());
    }

    @Test
    @DisplayName("승인된 펌웨어는 받은 속성 JSON 이 지금 것과 값으로 같으면 두 자료를 바꾼다. 글자의 꼴이 달라도 같다고 본다")
    void approvedFirmware_sameContent_isReplaced() {
        String received = registryJson("Enabled", "Disabled");
        approvedRegistryIs(received.replace(",", ",\n   ").replace("{", "{ "));

        assertThat(writer.store(9L, materials(received, setupDataUtf16()))).isEqualTo(new Stored());
        verify(registryStore).putCapture(org.mockito.ArgumentMatchers.eq(approved), any());
        verify(setupDataStore).putCapture(org.mockito.ArgumentMatchers.eq(approved), any());
        assertThat(approved.isApproved()).isTrue();
    }

    @Test
    @DisplayName("승인된 펌웨어는 받은 속성 JSON 이 지금 것과 다르면 아무것도 바꾸지 않고 무엇이 다른지를 돌려준다")
    void approvedFirmware_differentContent_needsReview() {
        approvedRegistryIs(registryJson("Enabled", "Disabled"));

        assertThat(writer.store(9L, materials(registryJson("Enabled", "Disabled", "Auto"), setupDataUtf16())))
                .isEqualTo(new NeedsReview("속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 1개가 있습니다."));
        verify(registryStore, never()).putCapture(any(), any());
        verify(setupDataStore, never()).putCapture(any(), any());
        assertThat(approved.isApproved()).isTrue();
    }

    @Test
    @DisplayName("승인된 펌웨어의 지금 속성 JSON 이 없거나 읽히지 않으면 다른 것으로 보고 바꾸지 않는다")
    void approvedFirmware_currentUnreadable_needsReview() {
        given(registryRepository.findByBoardBios_Id(9L)).willReturn(Optional.empty());
        assertThat(writer.store(9L, materials(registryJson("Enabled"), setupDataUtf16())))
                .isEqualTo(new NeedsReview(BiosCollectionMaterialWriter.APPROVED_UNREADABLE));

        approvedRegistryIs("{broken");
        assertThat(writer.store(9L, materials(registryJson("Enabled"), setupDataUtf16())))
                .isEqualTo(new NeedsReview(BiosCollectionMaterialWriter.APPROVED_UNREADABLE));
        verify(registryStore, never()).putCapture(any(), any());
    }

    @Test
    @DisplayName("승인된 펌웨어라도 받은 자료를 읽지 못하면 견주기 전에 거절한다")
    void approvedFirmware_unreadableReceived_isRejected() {
        approvedRegistryIs(registryJson("Enabled"));

        assertThat(writer.store(9L, materials("{broken", setupDataUtf16())))
                .isEqualTo(new Rejected(BiosCollectionMaterialWriter.REGISTRY_UNREADABLE));
    }

    @Test
    @DisplayName("펌웨어가 없거나 휴지통에 있으면 저장하지 않는다")
    void missingFirmware() {
        given(biosRepository.findById(1L)).willReturn(Optional.empty());

        assertThat(writer.store(1L, materials(registryJson("Enabled"), setupDataUtf16())))
                .isEqualTo(new Rejected(BiosCollectionMaterialWriter.FIRMWARE_GONE));
    }
}
