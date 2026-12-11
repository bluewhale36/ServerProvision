package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingBoardCardResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateCreateViewResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateCreateViewResponse.CopyPrefill;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateCreateViewResponse.NotCarried;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareSelectResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareSelectResponse.CopySource;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareSelectResponse.Option;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.domain.vo.CopyName;
import com.example.serverprovision.provisioning.dto.response.BiosSetupPageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * 템플릿을 새로 만드는 길의 화면들. 메인보드 카드, 기준 펌웨어 선택, 작성 편집 화면이다.
 * 복제도 같은 길을 쓰고, 원본의 값 가운데 새 기준 펌웨어에 맞는 것만 작성 화면에 채운다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class BiosTemplateAuthoringQueryService {

    private static final String NOT_ON_SCREEN = "이 펌웨어의 편집 화면에 없는 항목";

    private final BoardModelRepository boardModelRepository;
    private final BiosRepository biosRepository;
    private final BiosSettingTemplateRepository templateRepository;
    private final BiosRegistryResolver registryResolver;
    private final BiosTemplateFirmwarePolicy policy;

    /** 메인보드 카드. 휴지통의 메인보드는 뺀다. 기준으로 고를 수 있는 펌웨어가 없는 메인보드는 비활성으로 내린다. */
    public List<BiosSettingBoardCardResponse> findBoards() {
        return boardModelRepository.findAllByIsDeletedFalseOrderByVendorAscCreatedAtDesc().stream()
                .map(board -> new BiosSettingBoardCardResponse(
                        board.getId(),
                        board.getModelName(),
                        board.getVendor().name(),
                        liveFirmwares(board.getId()).stream().anyMatch(firmware -> policy.eligibilityBlock(firmware).isEmpty()),
                        board.isSupported()))
                .toList();
    }

    /** 기준 펌웨어 선택 화면. */
    public BiosTemplateFirmwareSelectResponse firmwareOptions(Long boardModelId) {
        BoardModel board = boardModelRepository.findByIdAndIsDeletedFalse(boardModelId)
                .orElseThrow(() -> new BoardModelNotFoundException(boardModelId));
        return selectResponse(board, null);
    }

    /** 복제의 기준 펌웨어 선택 화면. 원본과 같은 메인보드의 펌웨어에서 고른다. */
    public BiosTemplateFirmwareSelectResponse copyFirmwareOptions(Long templateId) {
        BiosSettingTemplate source = findTemplate(templateId);
        return selectResponse(source.getBoardModel(), source);
    }

    /**
     * 작성 편집 화면. 고른 펌웨어의 자료로 연다. 기준으로 고를 수 없는 펌웨어는 404 다.
     *
     * @param fromTemplateId 복제하는 원본. 새로 작성하면 null 이다
     */
    public BiosSettingTemplateCreateViewResponse createView(Long boardModelId, Long biosId, Long fromTemplateId) {
        BoardBIOS base = biosRepository.findByIdAndBoardModel_Id(biosId, boardModelId)
                .orElseThrow(() -> new BiosNotFoundException(boardModelId, biosId));
        policy.eligibilityBlock(base).ifPresent(block -> {
            throw BiosCatalogNotFoundException.notSelectable(block);
        });
        ResolvedBiosRegistry resolved = registryResolver.resolve(base);
        BiosSettingTemplate source = fromTemplateId == null ? null : sourceOf(fromTemplateId, boardModelId);
        Map<BiosAttributeName, String> carried = source == null ? Map.of() : carriedValues(source, resolved);

        BiosSetupPageResponse bios = BiosSetupPageResponse.of(resolved.menu(), attr -> attr.type().templatable(), carried);
        CopyPrefill copy = source == null ? null : copyPrefill(source, resolved, carried, bios.widgetAttributeNames());
        return new BiosSettingTemplateCreateViewResponse(
                boardModelId, base.getBoardModel().getModelName(),
                BiosTemplateFirmwareLabeler.of(liveFirmwares(boardModelId)).label(base),
                resolved.registryOriginBadge(), bios, copy);
    }

    /* ─────────────────────────── 내부 조립 ─────────────────────────── */

    private BiosTemplateFirmwareSelectResponse selectResponse(BoardModel board, BiosSettingTemplate source) {
        List<BoardBIOS> live = liveFirmwares(board.getId());
        BiosTemplateFirmwareLabeler labeler = BiosTemplateFirmwareLabeler.of(live);
        List<Option> options = live.stream()
                .map(firmware -> new Option(
                        labeler.label(firmware),
                        policy.eligibilityBlock(firmware).map(BiosTemplateFirmwareBlock::message).orElse(null),
                        firmware.isApproved() ? firmware.getApproval().getChangedAt() : null,
                        source != null && source.isBase(firmware)))
                .toList();
        return new BiosTemplateFirmwareSelectResponse(board.getId(), board.getModelName(), options,
                source == null ? null : new CopySource(source.getId(), source.getName()));
    }

    private List<BoardBIOS> liveFirmwares(Long boardModelId) {
        return biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(boardModelId);
    }

    private BiosSettingTemplate findTemplate(Long id) {
        return templateRepository.findById(id).orElseThrow(() -> new BiosSettingTemplateNotFoundException(id));
    }

    /** 복제의 원본. 다른 메인보드의 템플릿은 없는 것으로 본다. */
    private BiosSettingTemplate sourceOf(Long templateId, Long boardModelId) {
        BiosSettingTemplate source = findTemplate(templateId);
        if (!source.getBoardModel().getId().equals(boardModelId)) {
            throw new BiosSettingTemplateNotFoundException(templateId);
        }
        return source;
    }

    /** 원본의 값 가운데 새 기준 펌웨어의 속성 JSON 에 맞는 것. 화면의 선택 칸에 채울 폼 문자열이다. */
    private static Map<BiosAttributeName, String> carriedValues(BiosSettingTemplate source, ResolvedBiosRegistry resolved) {
        Set<BiosAttributeName> mismatched = new HashSet<>();
        source.staleAgainst(resolved.registry()).forEach(stale -> mismatched.add(stale.name()));
        Map<BiosAttributeName, String> carried = new LinkedHashMap<>();
        for (Map.Entry<BiosAttributeName, BiosAttributeValue> entry : source.getValues().entries().entrySet()) {
            if (!mismatched.contains(entry.getKey())) {
                carried.put(entry.getKey(), String.valueOf(entry.getValue().jsonValue()));
            }
        }
        return carried;
    }

    /**
     * 복제할 때 채울 내용과 옮기지 못한 값. 맞지 않는 값과, 값은 맞지만 새 기준 펌웨어의 편집 화면에 선택 칸이 없는 값이 옮겨지지 않는다.
     *
     * @param widgetNames 새 편집 화면에 선택 칸이 있는 속성 이름
     */
    private CopyPrefill copyPrefill(BiosSettingTemplate source, ResolvedBiosRegistry resolved,
                                    Map<BiosAttributeName, String> carried, Set<String> widgetNames) {
        List<NotCarried> notCarried = new ArrayList<>();
        for (BiosStaleValue stale : source.staleAgainst(resolved.registry())) {
            notCarried.add(new NotCarried(stale.name().value(), displayNameOf(resolved, stale.name()), stale.detail()));
        }
        int placed = 0;
        for (BiosAttributeName name : carried.keySet()) {
            if (widgetNames.contains(name.value())) {
                placed++;
            } else {
                notCarried.add(new NotCarried(name.value(), displayNameOf(resolved, name), NOT_ON_SCREEN));
            }
        }
        return new CopyPrefill(source.getId(), source.getName(), copyNameOf(source), source.getDescription(), placed,
                List.copyOf(notCarried));
    }

    private static String displayNameOf(ResolvedBiosRegistry resolved, BiosAttributeName name) {
        BiosAttribute attr = resolved.registry().get(name);
        return attr == null ? null : attr.trimmedDisplayName();
    }

    /** "원본 이름 복사본" 규칙으로 아직 쓰이지 않은 첫 이름. 화면에서 고칠 수 있다. */
    private String copyNameOf(BiosSettingTemplate source) {
        CopyName copyName = new CopyName(source.getName());
        return IntStream.iterate(1, n -> n + 1)
                .mapToObj(copyName::candidate)
                .filter(candidate -> !templateRepository.existsByName(candidate))
                .findFirst()
                .orElseThrow();
    }
}
