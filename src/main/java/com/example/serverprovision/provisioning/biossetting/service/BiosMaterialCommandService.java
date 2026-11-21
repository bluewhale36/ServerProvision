package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialBlock;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosVersionViolation;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialFormatException;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialStore;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialUpload;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * BIOS 자료 업로드 · 삭제(S23-2-1). 검사 순서는 보드(404), 권한(403), 종류 · 버전 · 파일 형식(400), BMC 채집본 충돌(409)이다.
 * 권한이 없는 사람에게는 입력이 틀렸다는 말보다 권한이 없다는 말이 먼저다.
 */
@Service
public class BiosMaterialCommandService {

    static final long MAX_BYTES = 8L * 1024 * 1024;

    private final BoardModelRepository boardModelRepository;
    private final BiosRegistryParser registryParser;
    private final BiosSetupDataParser setupDataParser;
    private final Clock clock;
    private final Map<BiosMaterialKind, BiosMaterialStore> stores = new EnumMap<>(BiosMaterialKind.class);

    public BiosMaterialCommandService(BoardModelRepository boardModelRepository, BiosRegistryParser registryParser,
                                      BiosSetupDataParser setupDataParser, Clock clock, List<BiosMaterialStore> stores) {
        this.boardModelRepository = boardModelRepository;
        this.registryParser = registryParser;
        this.setupDataParser = setupDataParser;
        this.clock = clock;
        stores.forEach(store -> this.stores.put(store.kind(), store));
    }

    @Transactional
    public void upload(Long boardModelId, BiosMaterialKind kind, String rawVersion, MultipartFile file,
                       Collection<Role> roles, String actor) {
        BoardModel board = activeBoard(boardModelId);
        throwIfBlocked(BiosMaterialPolicy.manageBlock(roles));
        if (kind == null) {
            throw new BiosMaterialFormatException("자료 종류를 골라야 합니다.", "kind");
        }
        BiosVersion version = parseVersion(rawVersion);
        BiosMaterialUpload upload = inspect(kind, file, actor);
        BiosMaterialStore store = stores.get(kind);
        throwIfBlocked(BiosMaterialPolicy.uploadConflict(store.existingOrigin(board.getId(), version).orElse(null)));
        store.putUpload(board, version, upload);
    }

    @Transactional
    public void delete(Long boardModelId, BiosMaterialKind kind, Long materialId, Collection<Role> roles) {
        BoardModel board = activeBoard(boardModelId);
        throwIfBlocked(BiosMaterialPolicy.manageBlock(roles));
        BiosMaterialStore store = stores.get(kind);
        throwIfBlocked(BiosMaterialPolicy.deleteConflict(store.originOf(board.getId(), materialId)));
        store.delete(board.getId(), materialId);
    }

    private BoardModel activeBoard(Long boardModelId) {
        return boardModelRepository.findByIdAndIsDeletedFalse(boardModelId)
                .orElseThrow(() -> new BoardModelNotFoundException(boardModelId));
    }

    private static void throwIfBlocked(Optional<BiosMaterialBlock> block) {
        if (block.isPresent()) {
            throw block.get().toException();
        }
    }

    private static BiosVersion parseVersion(String raw) {
        Optional<BiosVersionViolation> violation = BiosVersion.violationOf(raw);
        if (violation.isPresent()) {
            throw new BiosMaterialFormatException(violation.get().message(), BiosMaterialFormatException.FIELD_VERSION);
        }
        return BiosVersion.of(raw);
    }

    /** 파일 고름 · 확장자 · 빈 파일 · 크기를 본 뒤 형식(실제 파서로 읽기)을 본다. */
    private BiosMaterialUpload inspect(BiosMaterialKind kind, MultipartFile file, String actor) {
        checkFile(kind, file);
        byte[] content = read(file);
        int items;
        try {
            items = kind.inspect(content, registryParser, setupDataParser);
        } catch (RuntimeException notThatFormat) {
            throw new BiosMaterialFormatException(kind.formatMessage(), BiosMaterialFormatException.FIELD_FILE);
        }
        return new BiosMaterialUpload(content, file.getOriginalFilename(), items, actor, LocalDateTime.now(clock));
    }

    private static void checkFile(BiosMaterialKind kind, MultipartFile file) {
        if (file == null || file.getOriginalFilename() == null || file.getOriginalFilename().isBlank()) {
            throw new BiosMaterialFormatException("파일을 골라야 합니다.", BiosMaterialFormatException.FIELD_FILE);
        }
        if (!kind.acceptsFileName(file.getOriginalFilename())) {
            throw new BiosMaterialFormatException(kind.extensionMessage(), BiosMaterialFormatException.FIELD_FILE);
        }
        if (file.isEmpty()) {
            throw new BiosMaterialFormatException("빈 파일은 올릴 수 없습니다.", BiosMaterialFormatException.FIELD_FILE);
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BiosMaterialFormatException("파일은 8 MB 까지 올릴 수 있습니다.", BiosMaterialFormatException.FIELD_FILE);
        }
    }

    private static byte[] read(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new BiosMaterialFormatException("파일을 읽지 못했습니다.", BiosMaterialFormatException.FIELD_FILE);
        }
    }
}
