package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.exception.BoardAutoRegisterRaceException;
import com.example.serverprovision.execution.exception.BoardModelInTrashException;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.BoardSupportStatus;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** S23-2-4 — 처음 보는 모델의 자동 등록. 새 모델 · 휴지통 동명 · 동시 생성 · 모델명답지 않은 보고. */
class BoardAutoRegistrarTest {

    private final BoardModelRepository repository = mock(BoardModelRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-22T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    private final BoardAutoRegistrar registrar = new BoardAutoRegistrar(repository, clock);

    @Test
    @DisplayName("새 모델 — 정규화 이름 · 활성 · 미검증 · 보고 원본과 시각을 적은 설명으로 저장한다")
    void newModel_savedUnverified() {
        given(repository.findByVendorAndModelName(Vendor.GIGABYTE, "MS99-XX0")).willReturn(Optional.empty());
        given(repository.saveAndFlush(any(BoardModel.class))).willAnswer(inv -> inv.getArgument(0));

        BoardModel saved = registrar.register(Vendor.GIGABYTE, "MS99-XX0-000", "MS99-XX0");

        assertThat(saved.getModelName()).isEqualTo("MS99-XX0");
        assertThat(saved.getVendor()).isEqualTo(Vendor.GIGABYTE);
        assertThat(saved.isEnabled()).isTrue();
        assertThat(saved.getSupport().getStatus()).isEqualTo(BoardSupportStatus.UNVERIFIED);
        assertThat(saved.getDescription()).isEqualTo("PXE 자동 등록(보고 MS99-XX0-000, 2026-11-22 10:00)");
    }

    @Test
    @DisplayName("휴지통에 같은 이름 — 자동 등록하지 않고 BoardModelInTrashException")
    void sameNameInTrash_rejected() {
        given(repository.findByVendorAndModelName(Vendor.GIGABYTE, "MS99-XX0"))
                .willReturn(Optional.of(BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS99-XX0").build()));

        assertThatThrownBy(() -> registrar.register(Vendor.GIGABYTE, "MS99-XX0-000", "MS99-XX0"))
                .isInstanceOf(BoardModelInTrashException.class)
                .satisfies(e -> assertThat(((BoardModelInTrashException) e).pxeNotice()).contains("MS99-XX0 is in trash"));
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("동시 생성 — UNIQUE 위반을 BoardAutoRegisterRaceException(409)으로 바꾼다")
    void uniqueRace_becomesConflict() {
        given(repository.findByVendorAndModelName(Vendor.GIGABYTE, "MS99-XX0")).willReturn(Optional.empty());
        given(repository.saveAndFlush(any(BoardModel.class))).willThrow(new DataIntegrityViolationException("uk"));

        assertThatThrownBy(() -> registrar.register(Vendor.GIGABYTE, "MS99-XX0-000", "MS99-XX0"))
                .isInstanceOf(BoardAutoRegisterRaceException.class);
    }

    @Test
    @DisplayName("모델명답지 않은 보고(빈 값 · 공백 · 줄바꿈 · 128자 초과) — 자동 등록하지 않고 종전처럼 BoardModelNotFoundException")
    void unregistrableName_rejectedBeforeQuery() {
        for (String bad : new String[]{null, "", "MS99 XX0", "MS99\necho x", "A".repeat(129)}) {
            assertThatThrownBy(() -> registrar.register(Vendor.GIGABYTE, bad, bad))
                    .isInstanceOf(BoardModelNotFoundException.class);
        }
        verify(repository, never()).findByVendorAndModelName(any(), any());
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("저장되는 보드 행 — 모델명이 정규화 이름 그대로다(보고 원본의 -000 접미 없음)")
    void savedRow_usesCanonicalName() {
        given(repository.findByVendorAndModelName(Vendor.GIGABYTE, "MS99-XX0")).willReturn(Optional.empty());
        given(repository.saveAndFlush(any(BoardModel.class))).willAnswer(inv -> inv.getArgument(0));

        registrar.register(Vendor.GIGABYTE, "MS99-XX0-000", "MS99-XX0");

        ArgumentCaptor<BoardModel> captor = ArgumentCaptor.forClass(BoardModel.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getModelName()).isEqualTo("MS99-XX0");
    }
}
