package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialConflictException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialFormatException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialNotFoundException;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialStore;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialUpload;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.example.serverprovision.support.BiosMaterialFixtures.registryJson;
import static com.example.serverprovision.support.BiosMaterialFixtures.setupDataUtf16;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** S23-2-1 — 업로드 · 삭제의 검사 순서(보드 404 → 권한 403 → 종류 · 버전 · 파일 400 → 채집본 409)와 저장 위임. */
class BiosMaterialCommandServiceTest {

    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);
    private static final Set<Role> USER = Set.of(Role.USER);

    private final BoardModelRepository boardModelRepository = mock(BoardModelRepository.class);
    private final BiosMaterialStore registryStore = mock(BiosMaterialStore.class);
    private final BiosMaterialStore setupDataStore = mock(BiosMaterialStore.class);
    private final BoardModel board = mock(BoardModel.class);
    private BiosMaterialCommandService service;

    @BeforeEach
    void setUp() {
        given(registryStore.kind()).willReturn(BiosMaterialKind.REGISTRY);
        given(setupDataStore.kind()).willReturn(BiosMaterialKind.SETUP_DATA);
        given(board.getId()).willReturn(5L);
        given(boardModelRepository.findByIdAndIsDeletedFalse(5L)).willReturn(Optional.of(board));
        given(registryStore.existingOrigin(any(), any())).willReturn(Optional.empty());
        given(setupDataStore.existingOrigin(any(), any())).willReturn(Optional.empty());
        service = new BiosMaterialCommandService(boardModelRepository, new BiosRegistryParser(), new BiosSetupDataParser(),
                Clock.fixed(Instant.parse("2026-11-21T01:00:00Z"), ZoneId.of("Asia/Seoul")),
                List.of(registryStore, setupDataStore));
    }

    private static MockMultipartFile json(String body) {
        return new MockMultipartFile("file", "BiosAttributeRegistry.json", "application/json", body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("레지스트리 업로드: 파서가 읽은 속성 수 · 올린 사람 · 시각을 실어 저장소에 넘긴다")
    void uploadRegistry_delegatesToStore() {
        service.upload(5L, BiosMaterialKind.REGISTRY, " F44 ", json(registryJson("Disable", "Enable")), ADMIN, "ops");

        ArgumentCaptor<BiosMaterialUpload> upload = ArgumentCaptor.forClass(BiosMaterialUpload.class);
        verify(registryStore).putUpload(eq(board), eq(BiosVersion.of("F44")), upload.capture());
        assertThat(upload.getValue().itemCount()).isEqualTo(1);
        assertThat(upload.getValue().uploadedBy()).isEqualTo("ops");
        assertThat(upload.getValue().at()).hasHour(10);
    }

    @Test
    @DisplayName("메뉴 자료 업로드: UTF-16LE BOM XML 을 실제 파서로 읽어 페이지 수를 센다")
    void uploadSetupData_parsesUtf16() {
        service.upload(5L, BiosMaterialKind.SETUP_DATA, "F44",
                new MockMultipartFile("file", "SetupData.xml", "text/xml", setupDataUtf16()), ADMIN, "ops");

        ArgumentCaptor<BiosMaterialUpload> upload = ArgumentCaptor.forClass(BiosMaterialUpload.class);
        verify(setupDataStore).putUpload(eq(board), eq(BiosVersion.of("F44")), upload.capture());
        assertThat(upload.getValue().itemCount()).isEqualTo(1);
        assertThat(upload.getValue().fileName()).isEqualTo("SetupData.xml");
    }

    @Test
    @DisplayName("휴지통 보드 · 없는 보드는 404 가 먼저")
    void missingBoard_404() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(9L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.upload(9L, BiosMaterialKind.REGISTRY, "F44", json("{}"), ADMIN, "ops"))
                .isInstanceOf(BoardModelNotFoundException.class);
    }

    @Test
    @DisplayName("권한이 입력 오류보다 먼저: 일반 사용자가 깨진 파일을 올려도 403")
    void permissionBeforeFormat() {
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, "F 4", json("broken"), USER, "u"))
                .isInstanceOf(BoardAccessDeniedException.class)
                .hasMessage("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.");
    }

    @Test
    @DisplayName("400: 종류 없음 · 버전 비어 있음 · 허용 문자 밖 — 칸 이름과 문구")
    void inputViolations_400() {
        assertThatThrownBy(() -> service.upload(5L, null, "F44", json("{}"), ADMIN, "ops"))
                .isInstanceOf(BiosMaterialFormatException.class).hasMessage("자료 종류를 골라야 합니다.");
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, " ", json("{}"), ADMIN, "ops"))
                .isInstanceOf(BiosMaterialFormatException.class).hasMessage("BIOS 버전을 입력해야 합니다.")
                .extracting(e -> ((BiosMaterialFormatException) e).fieldName()).isEqualTo("biosVersion");
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, "F 4", json("{}"), ADMIN, "ops"))
                .hasMessage("BIOS 버전은 영문, 숫자, 점, 밑줄, 하이픈으로 64 자까지 입력해야 합니다.");
    }

    @Test
    @DisplayName("400: 파일 안 고름 · 빈 파일 · 8 MB 초과 · 형식(레지스트리 아님 · 메뉴 자료 아님)")
    void fileViolations_400() {
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, "F44", null, ADMIN, "ops"))
                .hasMessage("파일을 골라야 합니다.");
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, "F44",
                new MockMultipartFile("file", "", "application/octet-stream", new byte[0]), ADMIN, "ops"))
                .hasMessage("파일을 골라야 합니다.");
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, "F44",
                new MockMultipartFile("file", "e.json", "application/json", new byte[0]), ADMIN, "ops"))
                .hasMessage("빈 파일은 올릴 수 없습니다.");
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, "F44",
                new MockMultipartFile("file", "big.json", "application/json", new byte[(int) BiosMaterialCommandService.MAX_BYTES + 1]), ADMIN, "ops"))
                .hasMessage("파일은 8 MB 까지 올릴 수 있습니다.");
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, "F44", json("{\"no\":1}"), ADMIN, "ops"))
                .hasMessage("BIOS 레지스트리 파일이 아닙니다.");
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.SETUP_DATA, "F44",
                new MockMultipartFile("file", "SetupData.xml", "text/xml", "<NotSetupData/>".getBytes(StandardCharsets.UTF_8)), ADMIN, "ops"))
                .hasMessage("BIOS 메뉴 자료 파일이 아닙니다.");
        verify(registryStore, never()).putUpload(any(), any(), any());
    }

    @Test
    @DisplayName("400: 확장자가 종류와 다르면 파서보다 먼저 거절한다(레지스트리 = .json, 메뉴 자료 = .xml, 대소문자 무관)")
    void extensionMismatch_400() {
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, "F44",
                new MockMultipartFile("file", "SetupData.xml", "text/xml", setupDataUtf16()), ADMIN, "ops"))
                .isInstanceOf(BiosMaterialFormatException.class)
                .hasMessage("BIOS 레지스트리는 JSON 파일(.json)만 올릴 수 있습니다.")
                .extracting(e -> ((BiosMaterialFormatException) e).fieldName()).isEqualTo("file");
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.SETUP_DATA, "F44", json(registryJson("A")), ADMIN, "ops"))
                .hasMessage("BIOS 메뉴 자료는 XML 파일(.xml)만 올릴 수 있습니다.");
        service.upload(5L, BiosMaterialKind.REGISTRY, "F44",
                new MockMultipartFile("file", "REGISTRY.JSON", "application/json", registryJson("A").getBytes(StandardCharsets.UTF_8)), ADMIN, "ops");
        verify(registryStore).putUpload(eq(board), eq(BiosVersion.of("F44")), any());
        verify(setupDataStore, never()).putUpload(any(), any(), any());
    }

    @Test
    @DisplayName("409: 같은 버전의 BMC 채집본이 있으면 업로드를 막는다 · 업로드본이면 교체(저장소가 지우고 넣음)")
    void capturedExists_409_uploadedReplaced() {
        given(registryStore.existingOrigin(5L, BiosVersion.of("F44"))).willReturn(Optional.of(BiosMaterialOrigin.CAPTURED));
        assertThatThrownBy(() -> service.upload(5L, BiosMaterialKind.REGISTRY, "F44", json(registryJson("A")), ADMIN, "ops"))
                .isInstanceOf(BiosMaterialConflictException.class).hasMessage("BMC 에서 받은 자료가 이미 있습니다.");

        given(registryStore.existingOrigin(5L, BiosVersion.of("F44"))).willReturn(Optional.of(BiosMaterialOrigin.UPLOADED));
        service.upload(5L, BiosMaterialKind.REGISTRY, "F44", json(registryJson("A")), ADMIN, "ops");
        verify(registryStore).putUpload(eq(board), eq(BiosVersion.of("F44")), any());
    }

    @Test
    @DisplayName("삭제: 업로드본은 지운다 · 채집본은 409 · 다른 보드의 id(forging)는 404 · 일반 사용자는 403")
    void delete() {
        given(setupDataStore.originOf(5L, 3L)).willReturn(BiosMaterialOrigin.UPLOADED);
        service.delete(5L, BiosMaterialKind.SETUP_DATA, 3L, ADMIN);
        verify(setupDataStore).delete(5L, 3L);

        given(setupDataStore.originOf(5L, 4L)).willReturn(BiosMaterialOrigin.CAPTURED);
        assertThatThrownBy(() -> service.delete(5L, BiosMaterialKind.SETUP_DATA, 4L, ADMIN))
                .hasMessage("BMC 에서 받은 자료는 지울 수 없습니다.");

        willThrow(new BiosMaterialNotFoundException(5L, 99L)).given(setupDataStore).originOf(5L, 99L);
        assertThatThrownBy(() -> service.delete(5L, BiosMaterialKind.SETUP_DATA, 99L, ADMIN))
                .isInstanceOf(BiosMaterialNotFoundException.class);

        assertThatThrownBy(() -> service.delete(5L, BiosMaterialKind.SETUP_DATA, 3L, USER))
                .isInstanceOf(BoardAccessDeniedException.class);
    }
}
