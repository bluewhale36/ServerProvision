package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialUploadFormResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BoardBiosMaterialsResponse;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialBlock;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialSummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 메인보드 목록 셋째 칸의 BIOS 자료 표(S23-2-1). 버튼 disabled 사유는 업로드 · 삭제 서버 가드와 같은 {@link BiosMaterialPolicy} 다. */
@Service
@RequiredArgsConstructor
public class BiosMaterialQueryService {

    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final BoardModelRepository boardModelRepository;
    private final BiosRegistrySnapshotRepository registryRepository;
    private final BiosSetupDataSnapshotRepository setupDataRepository;
    private final BiosRegistryResolver resolver;

    /** 목록에 그려지는 보드마다 자료 표를 만든다. 휴지통 보드는 자료를 다루지 않으므로 빠진다. */
    @Transactional(readOnly = true)
    public Map<Long, BoardBiosMaterialsResponse> forBoards(Collection<Long> boardModelIds, Collection<Role> roles) {
        String manageBlockReason = BiosMaterialPolicy.manageBlock(roles).map(BiosMaterialBlock::message).orElse(null);
        return boardModelRepository.findAllById(boardModelIds).stream()
                .filter(board -> !board.isDeleted())
                .collect(Collectors.toMap(BoardModel::getId, board -> materialsOf(board, manageBlockReason)));
    }

    /** 자료 추가 화면. 휴지통 · 없는 보드는 404, 관리자가 아니면 403(목록의 버튼이 먼저 막고 이것은 주소 직접 입력의 안전망이다). */
    @Transactional(readOnly = true)
    public BiosMaterialUploadFormResponse uploadForm(Long boardModelId, Collection<Role> roles) {
        BoardModel board = boardModelRepository.findByIdAndIsDeletedFalse(boardModelId)
                .orElseThrow(() -> new BoardModelNotFoundException(boardModelId));
        BiosMaterialPolicy.manageBlock(roles).ifPresent(block -> {
            throw block.toException();
        });
        return new BiosMaterialUploadFormResponse(board.getId(),
                board.getVendor().getDisplayName() + " " + board.getModelName(),
                resolver.bundleVersions(board).stream().map(BiosVersion::value).toList());
    }

    private BoardBiosMaterialsResponse materialsOf(BoardModel board, String manageBlockReason) {
        Map<BiosVersion, BiosMaterialSummary> registries = byVersion(registryRepository.findByBoardModel_IdOrderByCapturedAtDesc(board.getId()));
        Map<BiosVersion, BiosMaterialSummary> menus = byVersion(setupDataRepository.findByBoardModel_IdOrderByCapturedAtDesc(board.getId()));
        List<BiosVersion> bundles = resolver.bundleVersions(board);
        Optional<BiosVersion> top = resolver.topBundleVersion(board);

        List<BoardBiosMaterialsResponse.Row> rows = resolver.orderedVersions(board).stream()
                .map(v -> new BoardBiosMaterialsResponse.Row(v.value(), top.map(v::equals).orElse(false),
                        bundles.contains(v), cellOf(registries.get(v)), cellOf(menus.get(v))))
                .toList();
        return new BoardBiosMaterialsResponse(board.getId(), manageBlockReason, rows);
    }

    private static Map<BiosVersion, BiosMaterialSummary> byVersion(List<BiosMaterialSummary> rows) {
        return rows.stream().collect(Collectors.toMap(BiosMaterialSummary::getBiosVersion, Function.identity(), (a, b) -> a));
    }

    private static BoardBiosMaterialsResponse.Cell cellOf(BiosMaterialSummary row) {
        if (row == null) {
            return null;
        }
        boolean address = row.getSourceBmcIp() != null;
        String source = address ? row.getSourceBmcIp().value() : row.getUploadedBy();
        return new BoardBiosMaterialsResponse.Cell(row.getId(), row.getOrigin().label(), AT.format(row.getCapturedAt()),
                source, address, BiosMaterialPolicy.deleteConflict(row.getOrigin()).map(BiosMaterialBlock::message).orElse(null));
    }
}
