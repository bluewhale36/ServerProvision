package com.example.serverprovision.provisioning.setting.service.reference;

import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.global.entity.LifecycleEntity;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.example.serverprovision.provisioning.setting.exception.InvalidBiosTemplateSelectionException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * BASIC_SETTING 의 BIOS 세팅 템플릿 · 보드 참조 검사(U2-2-3, U10).
 *
 * <ul>
 *   <li>보드: 고른 보드마다 실존 404 / 비활성 409. 펌웨어 업데이트 단계와 같은 집합인지는 요청 검증이 본다.</li>
 *   <li>템플릿: 실존 404, 고른 보드의 템플릿이 아니면 400, 템플릿이 없는 보드가 있으면 400.</li>
 *   <li>같은 보드의 템플릿끼리 선언 펌웨어(기준 · 호환)가 겹치면 400. 펌웨어 하나에 쓸 템플릿이 둘이 되기 때문이다.</li>
 *   <li>보드 하나에 BIOS 버전을 지정했으면 그 버전을 선언하지 않은 템플릿은 400(U12). '최신 버전' 은 막지 않는다(S25-3 D5, U10 A9).</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class BasicSettingReferenceInspector implements ProcessReferenceInspector {

    private final BiosSettingTemplateRepository biosSettingTemplateRepository;
    private final ChosenBoardReader chosenBoardReader;
    private final BoardModelRepository boardModelRepository;
    private final BiosRepository biosRepository;
    private final BiosTemplateFirmwarePolicy firmwarePolicy;

    @Override
    public SettingProcessType target() {
        return SettingProcessType.BASIC_SETTING;
    }

    @Override
    public void validateReferences(AbstractProcessRequest process, ProcessValidationContext context) {
        BasicSettingRequest basicSetting = (BasicSettingRequest) process;
        BoardModelSelectionRequest selection = basicSetting.getBoardModel();
        Map<Long, String> boardNames = chosenBoards(selection);
        Map<Long, List<BiosSettingTemplate>> byBoard = new LinkedHashMap<>();
        for (Long templateId : basicSetting.getBiosSettingTemplateIds()) {
            BiosSettingTemplate template = biosSettingTemplateRepository.findById(templateId)
                    .orElseThrow(() -> new BiosSettingTemplateNotFoundException(templateId));
            if (selection != null && !selection.accepts(template.getBoardModel().getId())) {
                throw InvalidBiosTemplateSelectionException.boardMismatch(template.getName());
            }
            byBoard.computeIfAbsent(template.getBoardModel().getId(), id -> new ArrayList<>()).add(template);
        }
        List<String> missing = boardNames.entrySet().stream()
                .filter(board -> !byBoard.containsKey(board.getKey()))
                .map(Map.Entry::getValue)
                .toList();
        if (!missing.isEmpty()) {
            throw InvalidBiosTemplateSelectionException.missingTemplate(String.join(", ", missing));
        }
        byBoard.values().forEach(this::rejectOverlap);
        pinnedBios(context).ifPresent(pinned -> byBoard.values().forEach(templates -> rejectUndeclared(templates, pinned)));
    }

    /** 펌웨어 업데이트 단계가 보드 하나에 BIOS 버전을 지정했으면 그 펌웨어. 없는 id 는 그 단계의 검사기가 404 로 거절한다. */
    private Optional<BoardBIOS> pinnedBios(ProcessValidationContext context) {
        return Optional.ofNullable(context)
                .flatMap(ProcessValidationContext::firmwareStep)
                .flatMap(BasicUpdateRequest::pinnedBiosFirmwareId)
                .flatMap(biosRepository::findById);
    }

    /** 조회 창이 흐리게 두는 줄과 같은 판정이다(BiosTemplateFirmwarePolicy.pinnedBlockReason). */
    private void rejectUndeclared(List<BiosSettingTemplate> templates, BoardBIOS pinned) {
        for (BiosSettingTemplate template : templates) {
            firmwarePolicy.pinnedBlockReason(template, pinned).ifPresent(reason -> {
                throw InvalidBiosTemplateSelectionException.pinnedNotDeclared(template.getName(), reason);
            });
        }
    }

    /** 고른 보드마다 고를 수 있는 보드인지 확인하고 이름을 돌려준다. 옛 자동 감지는 고른 보드가 없다. */
    private Map<Long, String> chosenBoards(BoardModelSelectionRequest selection) {
        Map<Long, String> names = new LinkedHashMap<>();
        if (selection == null || selection.isAuto()) {
            return names;
        }
        for (Long boardId : selection.boardModelIds()) {
            names.put(boardId, chosenBoardReader.require(boardId).getModelName());
        }
        return names;
    }

    /** 같은 보드의 템플릿 둘이 같은 펌웨어를 선언하면 거절한다. */
    private void rejectOverlap(List<BiosSettingTemplate> boardTemplates) {
        for (int i = 0; i < boardTemplates.size(); i++) {
            for (int j = i + 1; j < boardTemplates.size(); j++) {
                BiosSettingTemplate first = boardTemplates.get(i);
                BiosSettingTemplate second = boardTemplates.get(j);
                first.declaredFirmwareIds().stream()
                        .filter(second::declares)
                        .findFirst()
                        .ifPresent(firmwareId -> {
                            throw InvalidBiosTemplateSelectionException.overlappingFirmware(
                                    first.getName(), second.getName(), versionOf(firmwareId));
                        });
            }
        }
    }

    private String versionOf(Long firmwareId) {
        return biosRepository.findById(firmwareId).map(BoardBIOS::getVersion).orElse("#" + firmwareId);
    }

    @Override
    public List<String> describeDeprecatedReferences(AbstractProcessRequest process) {
        BasicSettingRequest basicSetting = (BasicSettingRequest) process;
        List<String> names = new ArrayList<>();
        if (basicSetting.getBoardModel() != null) {
            basicSetting.getBoardModel().boardModelIds().forEach(boardId ->
                    boardModelRepository.findByIdAndIsDeletedFalse(boardId)
                            .filter(LifecycleEntity::isDeprecated)
                            .ifPresent(b -> names.add("메인보드 " + b.getModelName())));
        }
        // 템플릿 자체는 lifecycle 비대상(U2-2 확정) — deprecated 개념 없음.
        return names;
    }
    /**
     * MK4-2 — 파일 실체가 있는 자원을 참조하지 않는다. 이 단계가 지목하는 BIOS 세팅 템플릿과
     * 메인보드 모델은 값과 분류를 담은 논리 자원이라 디스크에 대조할 파일이 없다.
     */
    @Override
    public List<ResourceKey> referencedResources(AbstractProcessRequest process) {
        return List.of();
    }

}
