package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.setupDataUtf16;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedRegistry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 자료 저장소 동작. 펌웨어마다 한 행이라 올린 것을 바꿀 때는 지우고 반영한 뒤 새 행을 넣는다. */
class BiosMaterialStoreTest {

    private final BoardBIOS bios = firmware(7L, board(5L, "MS04-CE0"), "F31");

    @Test
    @DisplayName("속성 JSON: 그 펌웨어의 기존 행을 지우고 flush 한 뒤 새 행을 넣는다. 올리기 서비스가 UTF-8 로 맞춘 본문을 글자 그대로 저장한다")
    void registry_replacesAndStoresTheBodyAsText() {
        BiosRegistrySnapshotRepository repository = mock(BiosRegistrySnapshotRepository.class);
        BiosRegistrySnapshot old = uploadedRegistry(1L, bios, "{}");
        given(repository.findByBoardBios_Id(7L)).willReturn(Optional.of(old));
        RegistryMaterialStore store = new RegistryMaterialStore(repository);

        store.putUpload(bios, new BiosMaterialUpload("{\"a\":\"부팅\"}".getBytes(StandardCharsets.UTF_8),
                "r.json", 3, "ops", AT));

        InOrder order = inOrder(repository);
        order.verify(repository).delete(old);
        order.verify(repository).flush();
        ArgumentCaptor<BiosRegistrySnapshot> saved = ArgumentCaptor.forClass(BiosRegistrySnapshot.class);
        order.verify(repository).save(saved.capture());
        assertThat(saved.getValue().getRegistryJson()).isEqualTo("{\"a\":\"부팅\"}");
        assertThat(saved.getValue().getOrigin()).isEqualTo(BiosMaterialOrigin.UPLOADED);
        assertThat(saved.getValue().getUploadedBy()).isEqualTo("ops");
        assertThat(saved.getValue().getAttributeCount()).isEqualTo(3);
        assertThat(saved.getValue().getBoardBios()).isSameAs(bios);
        assertThat(saved.getValue().getBiosVersion()).isEqualTo(BiosVersion.of("F31"));
    }

    @Test
    @DisplayName("메뉴 XML: 기존 행이 없으면 지우지 않고 넣는다. 원본 바이트, SHA-256, 파일 이름, 페이지 수를 든다")
    void setupData_keepsBytesAndHash() {
        BiosSetupDataSnapshotRepository repository = mock(BiosSetupDataSnapshotRepository.class);
        given(repository.findByBoardBios_Id(7L)).willReturn(Optional.empty());
        SetupDataMaterialStore store = new SetupDataMaterialStore(repository);
        byte[] xml = setupDataUtf16();

        store.putUpload(bios, new BiosMaterialUpload(xml, "SetupData.xml", 1, "ops", AT));

        verify(repository, never()).delete(org.mockito.ArgumentMatchers.any(BiosSetupDataSnapshot.class));
        ArgumentCaptor<BiosSetupDataSnapshot> saved = ArgumentCaptor.forClass(BiosSetupDataSnapshot.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getContent()).isEqualTo(xml);
        assertThat(saved.getValue().getContentSha256()).hasSize(64);
        assertThat(saved.getValue().getFileName()).isEqualTo("SetupData.xml");
        assertThat(saved.getValue().getPageCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("있는 행의 출처를 돌려주고, 행이 없는 펌웨어의 자료를 지우려 하면 404 다")
    void existingOriginAndDelete() {
        BiosRegistrySnapshotRepository repository = mock(BiosRegistrySnapshotRepository.class);
        BiosRegistrySnapshot row = uploadedRegistry(1L, bios, "{}");
        given(repository.findByBoardBios_Id(7L)).willReturn(Optional.of(row));
        given(repository.findByBoardBios_Id(8L)).willReturn(Optional.empty());
        RegistryMaterialStore store = new RegistryMaterialStore(repository);

        assertThat(store.existingOrigin(7L)).contains(BiosMaterialOrigin.UPLOADED);
        assertThat(store.existingOrigin(8L)).isEmpty();
        store.delete(7L);
        verify(repository).delete(row);
        assertThatThrownBy(() -> store.delete(8L)).isInstanceOf(BiosMaterialNotFoundException.class);
    }

    @Test
    @DisplayName("채집: 있던 행을 지우고 flush 한 뒤 채집 행을 넣는다. 출처는 채집이고 받은 때, BMC 주소, 서버, 펌웨어의 버전을 든다")
    void capture_replacesWithCapturedRow() {
        BiosRegistrySnapshotRepository repository = mock(BiosRegistrySnapshotRepository.class);
        BiosRegistrySnapshot old = uploadedRegistry(1L, bios, "{}");
        given(repository.findByBoardBios_Id(7L)).willReturn(Optional.of(old));
        java.util.UUID server = java.util.UUID.randomUUID();
        var bmc = com.example.serverprovision.execution.vo.IpAddressVO.of("10.10.0.51");

        new RegistryMaterialStore(repository).putCapture(bios,
                new BiosMaterialCapture("{\"a\":1}".getBytes(StandardCharsets.UTF_8), 287, AT, bmc, server));

        InOrder order = inOrder(repository);
        order.verify(repository).delete(old);
        order.verify(repository).flush();
        ArgumentCaptor<BiosRegistrySnapshot> saved = ArgumentCaptor.forClass(BiosRegistrySnapshot.class);
        order.verify(repository).save(saved.capture());
        assertThat(saved.getValue().getOrigin()).isEqualTo(BiosMaterialOrigin.CAPTURED);
        assertThat(saved.getValue().getRegistryJson()).isEqualTo("{\"a\":1}");
        assertThat(saved.getValue().getAttributeCount()).isEqualTo(287);
        assertThat(saved.getValue().getCapturedAt()).isEqualTo(AT);
        assertThat(saved.getValue().getSourceBmcIp()).isEqualTo(bmc);
        assertThat(saved.getValue().getGuestServerId()).isEqualTo(server);
        assertThat(saved.getValue().getBiosVersion()).isEqualTo(BiosVersion.of("F31"));
        assertThat(saved.getValue().getUploadedBy()).isNull();
    }

    @Test
    @DisplayName("채집: 메뉴 XML 은 풀린 원본 바이트와 SHA-256, 페이지 수를 든다. 파일 이름은 없다")
    void capture_setupDataKeepsBytes() {
        BiosSetupDataSnapshotRepository repository = mock(BiosSetupDataSnapshotRepository.class);
        given(repository.findByBoardBios_Id(7L)).willReturn(Optional.empty());
        byte[] xml = setupDataUtf16();

        new SetupDataMaterialStore(repository).putCapture(bios, new BiosMaterialCapture(xml, 750, AT,
                com.example.serverprovision.execution.vo.IpAddressVO.of("10.10.0.51"), java.util.UUID.randomUUID()));

        ArgumentCaptor<BiosSetupDataSnapshot> saved = ArgumentCaptor.forClass(BiosSetupDataSnapshot.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getOrigin()).isEqualTo(BiosMaterialOrigin.CAPTURED);
        assertThat(saved.getValue().getContent()).isEqualTo(xml);
        assertThat(saved.getValue().getContentSha256()).hasSize(64);
        assertThat(saved.getValue().getPageCount()).isEqualTo(750);
        assertThat(saved.getValue().getFileName()).isNull();
    }
}
