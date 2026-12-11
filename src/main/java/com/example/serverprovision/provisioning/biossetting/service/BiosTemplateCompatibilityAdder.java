package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.spi.BiosCompatibleTemplateAdder;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosTemplateFirmwareRejectedException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 방금 승인한 BIOS 펌웨어를 고른 템플릿의 호환 펌웨어로 더한다. 승인의 트랜잭션에 참여한다.
 * 대 보는 것은 승인하는 펌웨어 하나다. 그 템플릿에 이미 든 다른 호환 펌웨어의 불일치는 보지 않는다.
 * 하나라도 거절되면 예외를 그대로 내보내 승인까지 되돌린다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BiosTemplateCompatibilityAdder implements BiosCompatibleTemplateAdder {

    private final BiosSettingTemplateRepository repository;
    private final BiosTemplateFirmwarePolicy policy;

    @Override
    @Transactional
    public int addCompatible(BoardBIOS approved, Collection<Long> templateIds) {
        List<BiosSettingTemplate> templates = templatesOf(approved, templateIds);
        ResolvedBiosRegistry opened = policy.readableMaterialsOf(approved)
                .orElseThrow(BiosTemplateFirmwareRejectedException::unreadableMaterials);
        int added = 0;
        for (BiosSettingTemplate template : templates) {
            if (template.isBase(approved) || template.isCompatible(approved)) {
                continue; // 창을 연 뒤 다른 사람이 이미 더했다
            }
            if (!policy.mismatchesAgainst(template.getValues(), opened).isEmpty()) {
                throw BiosTemplateFirmwareRejectedException.changedSinceConfirm(template.getName());
            }
            template.addCompatible(approved);
            added++;
        }
        log.info("[bios-template] 승인한 BIOS 펌웨어를 호환으로 추가 : biosId={}, 고른 템플릿 {}개, 추가 {}개",
                approved.getId(), templates.size(), added);
        return added;
    }

    /** 고른 템플릿을 id 순으로 읽는다. 없거나 다른 메인보드의 템플릿이 섞였으면 404 다. */
    private List<BiosSettingTemplate> templatesOf(BoardBIOS approved, Collection<Long> templateIds) {
        List<Long> ids = templateIds.stream().distinct().sorted().toList();
        List<BiosSettingTemplate> templates = repository.findAllByIdInOrderByIdAsc(ids);
        Long boardId = approved.getBoardModel().getId();
        Set<Long> sameBoard = templates.stream()
                .filter(template -> template.getBoardModel().getId().equals(boardId))
                .map(BiosSettingTemplate::getId)
                .collect(Collectors.toSet());
        ids.stream().filter(id -> !sameBoard.contains(id)).findFirst().ifPresent(missing -> {
            throw new BiosSettingTemplateNotFoundException(missing);
        });
        return templates;
    }
}
