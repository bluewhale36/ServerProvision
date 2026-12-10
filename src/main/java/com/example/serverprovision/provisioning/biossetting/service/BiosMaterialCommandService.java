package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialBlock;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialFormatException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialNotFoundException;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialStore;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialUpload;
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
 * BIOS 자료를 손으로 올리고 지운다. 검사 순서는 펌웨어 404, 권한 403, 종류와 파일 형식 400, 승인 잠금과 채집본 충돌 409 다.
 * 권한이 없는 사람에게는 입력이 틀렸다는 말보다 권한이 없다는 말이 먼저다.
 */
@Service
public class BiosMaterialCommandService {

    static final long MAX_BYTES = 8L * 1024 * 1024;

    private final BoardModelRepository boardModelRepository;
    private final BiosRepository biosRepository;
    private final BiosRegistryParser registryParser;
    private final BiosSetupDataParser setupDataParser;
    private final Clock clock;
    private final com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe firmwareUseProbe;
    private final Map<BiosMaterialKind, BiosMaterialStore> stores = new EnumMap<>(BiosMaterialKind.class);

    public BiosMaterialCommandService(BoardModelRepository boardModelRepository, BiosRepository biosRepository,
                                      BiosRegistryParser registryParser, BiosSetupDataParser setupDataParser,
                                      Clock clock, List<BiosMaterialStore> stores,
                                      com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe firmwareUseProbe) {
        this.firmwareUseProbe = firmwareUseProbe;
        this.boardModelRepository = boardModelRepository;
        this.biosRepository = biosRepository;
        this.registryParser = registryParser;
        this.setupDataParser = setupDataParser;
        this.clock = clock;
        stores.forEach(store -> this.stores.put(store.kind(), store));
    }

    @Transactional
    public void upload(Long boardId, Long biosId, BiosMaterialKind kind, MultipartFile file,
                       Collection<Role> roles, String actor) {
        BoardBIOS bios = liveBios(boardId, biosId);
        throwIfBlocked(BiosMaterialPolicy.manageBlock(roles));
        if (kind == null) {
            throw new BiosMaterialFormatException("자료 종류를 골라야 합니다.", "kind");
        }
        BiosMaterialUpload upload = inspect(kind, file, actor);
        BiosMaterialStore store = stores.get(kind);
        throwIfBlocked(BiosMaterialPolicy.uploadConflict(bios, store.existingOrigin(bios.getId()).orElse(null)));
        store.putUpload(bios, upload);
    }

    @Transactional
    public void delete(Long boardId, Long biosId, BiosMaterialKind kind, Collection<Role> roles) {
        BoardBIOS bios = liveBios(boardId, biosId);
        throwIfBlocked(BiosMaterialPolicy.manageBlock(roles));
        BiosMaterialStore store = stores.get(kind);
        BiosMaterialOrigin origin = store.existingOrigin(bios.getId()).orElseThrow(BiosMaterialNotFoundException::new);
        throwIfBlocked(BiosMaterialPolicy.deleteConflict(bios, origin));
        store.delete(bios.getId());
    }

    /** 살아 있는 보드의 살아 있는 펌웨어. 휴지통 펌웨어와 다른 보드의 펌웨어는 404 다. */
    private BoardBIOS liveBios(Long boardId, Long biosId) {
        boardModelRepository.findByIdAndIsDeletedFalse(boardId)
                .orElseThrow(() -> new BoardModelNotFoundException(boardId));
        BoardBIOS bios = biosRepository.findByIdAndBoardModel_Id(biosId, boardId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new BiosNotFoundException(boardId, biosId));
        firmwareUseProbe.inUseReason(biosId).ifPresent(reason -> {
            throw new com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException(reason);
        });
        return bios;
    }

    private static void throwIfBlocked(Optional<BiosMaterialBlock> block) {
        if (block.isPresent()) {
            throw block.get().toException();
        }
    }

    /**
     * 파일을 골랐는지, 확장자, 빈 파일, 크기를 본 뒤 형식을 실제 파서로 읽어 본다.
     * 파서에는 저장할 본문을 넘긴다. 올린 바이트를 넘기면 파서가 읽은 글자와 저장한 글자가 달라질 수 있다.
     */
    private BiosMaterialUpload inspect(BiosMaterialKind kind, MultipartFile file, String actor) {
        checkFile(kind, file);
        byte[] uploaded = read(file);
        try {
            byte[] body = kind.storedBody(uploaded);
            int items = kind.inspect(body, registryParser, setupDataParser);
            return new BiosMaterialUpload(body, file.getOriginalFilename(), items, actor, LocalDateTime.now(clock));
        } catch (RuntimeException notThatFormat) {
            throw new BiosMaterialFormatException(kind.formatMessage(), BiosMaterialFormatException.FIELD_FILE);
        }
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
