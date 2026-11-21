package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.board.entity.BoardModel;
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
import static com.example.serverprovision.support.BiosMaterialFixtures.setupDataUtf16;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedRegistry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** S23-2-1 — 저장소 동작: 같은 키의 업로드본은 지우고(flush) 새 행을 넣는다 · 다른 보드의 id 는 404 · 본문 변환. */
class BiosMaterialStoreTest {

    private final BoardModel board = mock(BoardModel.class);
    private static final BiosVersion F44 = BiosVersion.of("F44");

    @Test
    @DisplayName("레지스트리: 기존 업로드본을 지우고 flush 한 뒤 새 업로드본을 넣는다 · UTF-8 BOM 은 떼어 저장")
    void registry_replacesAndStripsBom() {
        BiosRegistrySnapshotRepository repository = mock(BiosRegistrySnapshotRepository.class);
        given(board.getId()).willReturn(5L);
        BiosRegistrySnapshot old = uploadedRegistry(1L, board, "F44", "{}");
        given(repository.findByBoardModel_IdAndBiosVersion(5L, F44)).willReturn(Optional.of(old));
        RegistryMaterialStore store = new RegistryMaterialStore(repository);

        store.putUpload(board, F44, new BiosMaterialUpload(("﻿{\"a\":1}").getBytes(StandardCharsets.UTF_8),
                "r.json", 3, "ops", AT));

        InOrder order = inOrder(repository);
        order.verify(repository).delete(old);
        order.verify(repository).flush();
        ArgumentCaptor<BiosRegistrySnapshot> saved = ArgumentCaptor.forClass(BiosRegistrySnapshot.class);
        order.verify(repository).save(saved.capture());
        assertThat(saved.getValue().getRegistryJson()).isEqualTo("{\"a\":1}");
        assertThat(saved.getValue().getOrigin()).isEqualTo(BiosMaterialOrigin.UPLOADED);
        assertThat(saved.getValue().getUploadedBy()).isEqualTo("ops");
        assertThat(saved.getValue().getAttributeCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("메뉴 자료: 원본 바이트 그대로 · SHA-256 · 파일 이름 · 페이지 수")
    void setupData_keepsBytesAndHash() {
        BiosSetupDataSnapshotRepository repository = mock(BiosSetupDataSnapshotRepository.class);
        given(board.getId()).willReturn(5L);
        given(repository.findByBoardModel_IdAndBiosVersion(5L, F44)).willReturn(Optional.empty());
        SetupDataMaterialStore store = new SetupDataMaterialStore(repository);
        byte[] xml = setupDataUtf16();

        store.putUpload(board, F44, new BiosMaterialUpload(xml, "SetupData.xml", 1, "ops", AT));

        ArgumentCaptor<BiosSetupDataSnapshot> saved = ArgumentCaptor.forClass(BiosSetupDataSnapshot.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getContent()).isEqualTo(xml);
        assertThat(saved.getValue().getContentSha256()).hasSize(64);
        assertThat(saved.getValue().getFileName()).isEqualTo("SetupData.xml");
        assertThat(saved.getValue().getPageCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 보드의 자료 id(forging) · 없는 id 는 404")
    void foreignId_notFound() {
        BiosRegistrySnapshotRepository repository = mock(BiosRegistrySnapshotRepository.class);
        given(repository.findByIdAndBoardModel_Id(9L, 5L)).willReturn(Optional.empty());
        RegistryMaterialStore store = new RegistryMaterialStore(repository);

        assertThatThrownBy(() -> store.originOf(5L, 9L)).isInstanceOf(BiosMaterialNotFoundException.class);
        assertThatThrownBy(() -> store.delete(5L, 9L)).isInstanceOf(BiosMaterialNotFoundException.class);
    }
}
