package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.ApprovedBiosLockedException;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialConflictException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialFormatException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialNotFoundException;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialStore;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialUpload;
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

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.registryJson;
import static com.example.serverprovision.support.BiosMaterialFixtures.setupDataUtf16;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 자료 올리기와 지우기의 검사 순서(펌웨어 404, 권한 403, 종류와 파일 400, 승인 잠금과 채집본 409)와 저장 위임. */
class BiosMaterialCommandServiceTest {

    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);
    private static final Set<Role> USER = Set.of(Role.USER);

    private final BoardModelRepository boardModelRepository = mock(BoardModelRepository.class);
    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosMaterialStore registryStore = mock(BiosMaterialStore.class);
    private final com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe firmwareUseProbe =
            org.mockito.Mockito.mock(com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe.class);
    private final BiosMaterialStore setupDataStore = mock(BiosMaterialStore.class);
    private final BoardModel board = board(5L, "MS04-CE0");
    private final BoardBIOS bios = firmware(7L, board, "F31");
    private final BoardBIOS approved = approvedFirmware(8L, board, "F30");
    private BiosMaterialCommandService service;

    @BeforeEach
    void setUp() {
        given(registryStore.kind()).willReturn(BiosMaterialKind.REGISTRY);
        given(setupDataStore.kind()).willReturn(BiosMaterialKind.SETUP_DATA);
        given(boardModelRepository.findByIdAndIsDeletedFalse(5L)).willReturn(Optional.of(board));
        given(biosRepository.findByIdAndBoardModel_Id(7L, 5L)).willReturn(Optional.of(bios));
        given(biosRepository.findByIdAndBoardModel_Id(8L, 5L)).willReturn(Optional.of(approved));
        given(registryStore.existingOrigin(any())).willReturn(Optional.empty());
        given(setupDataStore.existingOrigin(any())).willReturn(Optional.empty());
        service = new BiosMaterialCommandService(boardModelRepository, biosRepository, new BiosRegistryParser(),
                new BiosSetupDataParser(), Clock.fixed(Instant.parse("2026-11-30T01:00:00Z"), ZoneId.of("Asia/Seoul")),
                List.of(registryStore, setupDataStore), firmwareUseProbe);
    }

    private static MockMultipartFile json(String body) {
        return new MockMultipartFile("file", "BiosAttributeRegistry.json", "application/json", body.getBytes(StandardCharsets.UTF_8));
    }

    private static MockMultipartFile xml(byte[] body) {
        return new MockMultipartFile("file", "SetupData.xml", "text/xml", body);
    }

    @Test
    @DisplayName("속성 JSON 올리기: 파서가 읽은 속성 수, 올린 사람, 시각을 실어 그 펌웨어의 저장소에 넘긴다")
    void uploadRegistry_delegatesToStore() {
        service.upload(5L, 7L, BiosMaterialKind.REGISTRY, json(registryJson("Disable", "Enable")), ADMIN, "ops");

        ArgumentCaptor<BiosMaterialUpload> upload = ArgumentCaptor.forClass(BiosMaterialUpload.class);
        verify(registryStore).putUpload(eq(bios), upload.capture());
        assertThat(upload.getValue().itemCount()).isEqualTo(1);
        assertThat(upload.getValue().uploadedBy()).isEqualTo("ops");
        assertThat(upload.getValue().at()).hasHour(10);
    }

    @Test
    @DisplayName("메뉴 XML 올리기: UTF-16LE BOM XML 을 실제 파서로 읽어 페이지 수를 센다")
    void uploadSetupData_parsesUtf16() {
        service.upload(5L, 7L, BiosMaterialKind.SETUP_DATA, xml(setupDataUtf16()), ADMIN, "ops");

        ArgumentCaptor<BiosMaterialUpload> upload = ArgumentCaptor.forClass(BiosMaterialUpload.class);
        verify(setupDataStore).putUpload(eq(bios), upload.capture());
        assertThat(upload.getValue().itemCount()).isEqualTo(1);
        assertThat(upload.getValue().fileName()).isEqualTo("SetupData.xml");
    }

    private static MockMultipartFile jsonBytes(byte[] body) {
        return new MockMultipartFile("file", "BiosAttributeRegistry.json", "application/json", body);
    }

    private static byte[] withBom(byte[] body, int... bom) {
        byte[] out = new byte[bom.length + body.length];
        for (int i = 0; i < bom.length; i++) {
            out[i] = (byte) bom[i];
        }
        System.arraycopy(body, 0, out, bom.length, body.length);
        return out;
    }

    @Test
    @DisplayName("속성 JSON 올리기: UTF-16LE 로 저장한 파일은 BOM 이 있든 없든 UTF-8 본문으로 맞춰 넘긴다. 넘긴 본문은 파서가 다시 읽는다")
    void uploadRegistry_utf16_isStoredAsTheTextTheParserRead() {
        String json = registryJson("Disable", "Enable");
        byte[] utf16 = json.getBytes(StandardCharsets.UTF_16LE);

        service.upload(5L, 7L, BiosMaterialKind.REGISTRY, jsonBytes(withBom(utf16, 0xFF, 0xFE)), ADMIN, "ops");
        service.upload(5L, 7L, BiosMaterialKind.REGISTRY, jsonBytes(utf16), ADMIN, "ops");

        ArgumentCaptor<BiosMaterialUpload> upload = ArgumentCaptor.forClass(BiosMaterialUpload.class);
        verify(registryStore, org.mockito.Mockito.times(2)).putUpload(eq(bios), upload.capture());
        assertThat(upload.getAllValues()).allSatisfy(sent -> {
            assertThat(new String(sent.content(), StandardCharsets.UTF_8)).isEqualTo(json);
            assertThat(sent.itemCount()).isEqualTo(1);
            assertThat(new BiosRegistryParser().parse(new java.io.ByteArrayInputStream(sent.content())).attributes()).hasSize(1);
        });
    }

    @Test
    @DisplayName("속성 JSON 올리기: UTF-8 BOM 은 떼어 넘긴다. 글자를 풀 수 없는 파일은 400 이고 저장소에 닿지 않는다")
    void uploadRegistry_utf8Bom_andUndecodable() {
        String json = registryJson("Disable", "Enable");

        service.upload(5L, 7L, BiosMaterialKind.REGISTRY,
                jsonBytes(withBom(json.getBytes(StandardCharsets.UTF_8), 0xEF, 0xBB, 0xBF)), ADMIN, "ops");

        ArgumentCaptor<BiosMaterialUpload> upload = ArgumentCaptor.forClass(BiosMaterialUpload.class);
        verify(registryStore).putUpload(eq(bios), upload.capture());
        assertThat(new String(upload.getValue().content(), StandardCharsets.UTF_8)).isEqualTo(json);

        byte[] broken = withBom(json.getBytes(StandardCharsets.UTF_8), '{', '"', 0xC3, '"');
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY, jsonBytes(broken), ADMIN, "ops"))
                .isInstanceOf(BiosMaterialFormatException.class)
                .hasMessage("속성 JSON 파일이 아닙니다.");
        verify(registryStore).putUpload(any(), any());
    }

    @Test
    @DisplayName("404 가 먼저다: 휴지통 보드, 다른 보드의 펌웨어, 휴지통 펌웨어")
    void notFound_first() {
        given(boardModelRepository.findByIdAndIsDeletedFalse(6L)).willReturn(Optional.empty());
        given(biosRepository.findByIdAndBoardModel_Id(77L, 5L)).willReturn(Optional.empty());
        BoardBIOS trashed = BoardBIOS.builder().id(9L).boardModel(board).name("BIOS F29").version("F29")
                .isEnabled(true).isDeleted(true).build();
        given(biosRepository.findByIdAndBoardModel_Id(9L, 5L)).willReturn(Optional.of(trashed));

        assertThatThrownBy(() -> service.upload(6L, 7L, BiosMaterialKind.REGISTRY, json("{}"), USER, "u"))
                .isInstanceOf(BoardModelNotFoundException.class);
        assertThatThrownBy(() -> service.upload(5L, 77L, BiosMaterialKind.REGISTRY, json("{}"), USER, "u"))
                .isInstanceOf(BiosNotFoundException.class);
        assertThatThrownBy(() -> service.upload(5L, 9L, BiosMaterialKind.REGISTRY, json("{}"), ADMIN, "ops"))
                .isInstanceOf(BiosNotFoundException.class);
        assertThatThrownBy(() -> service.delete(5L, 9L, BiosMaterialKind.REGISTRY, ADMIN))
                .isInstanceOf(BiosNotFoundException.class);
    }

    @Test
    @DisplayName("권한이 입력 오류보다 먼저다: 사용자 등급이 깨진 파일을 올려도 403 이다")
    void permissionBeforeFormat() {
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY, json("broken"), USER, "u"))
                .isInstanceOf(BiosAccessDeniedException.class)
                .hasMessage("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.");
        assertThatThrownBy(() -> service.delete(5L, 7L, BiosMaterialKind.REGISTRY, USER))
                .isInstanceOf(BiosAccessDeniedException.class);
    }

    @Test
    @DisplayName("400: 종류를 고르지 않음, 파일을 고르지 않음, 빈 파일, 8 MB 초과")
    void inputViolations_400() {
        assertThatThrownBy(() -> service.upload(5L, 7L, null, json("{}"), ADMIN, "ops"))
                .isInstanceOf(BiosMaterialFormatException.class).hasMessage("자료 종류를 골라야 합니다.")
                .extracting(e -> ((BiosMaterialFormatException) e).fieldName()).isEqualTo("kind");
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY, null, ADMIN, "ops"))
                .hasMessage("파일을 골라야 합니다.");
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY,
                new MockMultipartFile("file", "", "application/octet-stream", new byte[0]), ADMIN, "ops"))
                .hasMessage("파일을 골라야 합니다.");
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY,
                new MockMultipartFile("file", "e.json", "application/json", new byte[0]), ADMIN, "ops"))
                .hasMessage("빈 파일은 올릴 수 없습니다.");
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY,
                new MockMultipartFile("file", "big.json", "application/json",
                        new byte[(int) BiosMaterialCommandService.MAX_BYTES + 1]), ADMIN, "ops"))
                .hasMessage("파일은 8 MB 까지 올릴 수 있습니다.");
        verify(registryStore, never()).putUpload(any(), any());
    }

    @Test
    @DisplayName("400: 형식이 다른 파일과 확장자가 종류와 다른 파일. 확장자는 파서보다 먼저 보고 대소문자를 가리지 않는다")
    void formatViolations_400() {
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY, json("{\"no\":1}"), ADMIN, "ops"))
                .hasMessage("속성 JSON 파일이 아닙니다.")
                .extracting(e -> ((BiosMaterialFormatException) e).fieldName()).isEqualTo("file");
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.SETUP_DATA,
                xml("<NotSetupData/>".getBytes(StandardCharsets.UTF_8)), ADMIN, "ops"))
                .hasMessage("메뉴 XML 파일이 아닙니다.");
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY, xml(setupDataUtf16()), ADMIN, "ops"))
                .hasMessage("속성 JSON 은 JSON 파일(.json)만 올릴 수 있습니다.");
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.SETUP_DATA, json(registryJson("A")), ADMIN, "ops"))
                .hasMessage("메뉴 XML 은 XML 파일(.xml)만 올릴 수 있습니다.");

        service.upload(5L, 7L, BiosMaterialKind.REGISTRY, new MockMultipartFile("file", "REGISTRY.JSON",
                "application/json", registryJson("A").getBytes(StandardCharsets.UTF_8)), ADMIN, "ops");
        verify(registryStore).putUpload(eq(bios), any());
        verify(setupDataStore, never()).putUpload(any(), any());
    }

    @Test
    @DisplayName("409: 승인된 펌웨어의 자료는 올리지도 지우지도 못한다")
    void approvedLocked_409() {
        given(registryStore.existingOrigin(8L)).willReturn(Optional.of(BiosMaterialOrigin.TRANSFERRED));

        assertThatThrownBy(() -> service.upload(5L, 8L, BiosMaterialKind.REGISTRY, json(registryJson("A")), ADMIN, "ops"))
                .isInstanceOf(ApprovedBiosLockedException.class)
                .hasMessage("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.");
        assertThatThrownBy(() -> service.delete(5L, 8L, BiosMaterialKind.REGISTRY, ADMIN))
                .isInstanceOf(ApprovedBiosLockedException.class);
        verify(registryStore, never()).putUpload(any(), any());
        verify(registryStore, never()).delete(any());
    }

    @Test
    @DisplayName("409: BMC 에서 받은 자료가 있으면 올리기를 막는다. 올린 것이나 넘긴 것이면 저장소가 바꾼다")
    void capturedExists_409_othersReplaced() {
        given(registryStore.existingOrigin(7L)).willReturn(Optional.of(BiosMaterialOrigin.CAPTURED));
        assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY, json(registryJson("A")), ADMIN, "ops"))
                .isInstanceOf(BiosMaterialConflictException.class).hasMessage("BMC 에서 받은 자료가 이미 있습니다.");

        given(registryStore.existingOrigin(7L)).willReturn(Optional.of(BiosMaterialOrigin.TRANSFERRED));
        service.upload(5L, 7L, BiosMaterialKind.REGISTRY, json(registryJson("A")), ADMIN, "ops");
        verify(registryStore).putUpload(eq(bios), any());
    }

    @Test
    @DisplayName("지우기: 올린 것은 지운다. BMC 에서 받은 것은 409, 자료가 없으면 404 다")
    void delete() {
        given(setupDataStore.existingOrigin(7L)).willReturn(Optional.of(BiosMaterialOrigin.UPLOADED));
        service.delete(5L, 7L, BiosMaterialKind.SETUP_DATA, ADMIN);
        verify(setupDataStore).delete(7L);

        given(setupDataStore.existingOrigin(7L)).willReturn(Optional.of(BiosMaterialOrigin.CAPTURED));
        assertThatThrownBy(() -> service.delete(5L, 7L, BiosMaterialKind.SETUP_DATA, ADMIN))
                .isInstanceOf(BiosMaterialConflictException.class).hasMessage("BMC 에서 받은 자료는 지울 수 없습니다.");

        assertThatThrownBy(() -> service.delete(5L, 7L, BiosMaterialKind.REGISTRY, ADMIN))
                .isInstanceOf(BiosMaterialNotFoundException.class);
    }
    @Test
    @DisplayName("쓰이는 중인 펌웨어: 자료 올리기와 지우기를 그 사유로 409 로 거절한다. 저장소를 건드리지 않는다")
    void inUse() {
        given(firmwareUseProbe.inUseReason(7L)).willReturn(Optional.of("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.upload(5L, 7L, BiosMaterialKind.REGISTRY,
                        json(registryJson("Disable", "Enable")), ADMIN, "ops"))
                .isInstanceOf(com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException.class).hasMessage("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.delete(5L, 7L, BiosMaterialKind.REGISTRY, ADMIN))
                .isInstanceOf(com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException.class);

        verify(registryStore, org.mockito.Mockito.never()).putUpload(any(), any());
        verify(registryStore, org.mockito.Mockito.never()).delete(any());
    }

}
