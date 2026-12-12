package com.example.serverprovision.provisioning.usage;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse;
import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse.Row;
import com.example.serverprovision.management.bios.dto.response.BiosRevokeDependentsResponse;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosApprovalTemplateRelation;
import com.example.serverprovision.management.bios.enums.BiosFirmwareDesignatedUse;
import com.example.serverprovision.management.bios.spi.BiosApprovalImpactProvider;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * BIOS 펌웨어의 승인과 승인 취소가 템플릿, 세팅 정의서, 할당에 주는 영향을 센다. 확인 창을 열 때만 돈다.
 * 값의 판정은 {@link BiosTemplateFirmwarePolicy} 가 하고 여기는 모으기만 한다. 승인 때의 호환 추가도 같은 판정을 부른다.
 */
@Service
@RequiredArgsConstructor
public class BiosApprovalImpactService implements BiosApprovalImpactProvider {

    private static final String COPY_URL = "/provisioning/bios-setting/%d/copy";

    private final BiosSettingTemplateRepository templateRepository;
    private final SettingDefinitionRepository definitionRepository;
    private final BiosTemplateFirmwarePolicy policy;
    private final ResourceUsageQuery usageQuery;

    @Override
    @Transactional(readOnly = true)
    public BiosApprovalTemplateImpactResponse templatesFor(BoardBIOS firmware) {
        List<BiosSettingTemplate> templates = templatesOf(firmware);
        Optional<ResolvedBiosRegistry> opened = policy.readableMaterialsOf(firmware);
        Map<Long, Long> definitions = definitionCountsOf(templates);
        // 여러 템플릿이 같은 호환 펌웨어를 둔다. 그 자료는 이 요청에서 한 번만 연다
        Map<Long, Optional<ResolvedBiosRegistry>> openedCompatibles = new HashMap<>();
        Function<BoardBIOS, Optional<ResolvedBiosRegistry>> materials =
                kept -> openedCompatibles.computeIfAbsent(kept.getId(), id -> policy.readableMaterialsOf(kept));
        List<Row> built = templates.stream()
                .map(template -> rowOf(template, firmware, opened, definitions, materials))
                .toList();
        Map<Long, Long> overlaps = overlapCountsOf(templates, built);
        List<Row> rows = built.stream()
                .map(row -> row.withOverlap(overlaps.getOrDefault(row.templateId(), 0L)))
                .sorted(Comparator.comparing(Row::relation)) // 같은 관계 안에서는 읽은 순서(이름 순)가 남는다
                .toList();
        return new BiosApprovalTemplateImpactResponse(opened.isPresent(), rows);
    }

    @Override
    @Transactional(readOnly = true)
    public BiosRevokeDependentsResponse dependentsOf(BoardBIOS firmware, Optional<BoardBIOS> nextTarget) {
        List<BiosSettingTemplate> templates = templatesOf(firmware);
        List<BiosSettingTemplate> newlyBlocked = nextTarget
                .map(next -> templates.stream()
                        .filter(template -> declares(template, firmware) && !declares(template, next))
                        .toList())
                .orElse(List.of());
        long blockedDefinitions = nextTarget.map(next -> blockedDefinitionCount(templates, firmware, next)).orElse(0L);
        return new BiosRevokeDependentsResponse(
                (int) templates.stream().filter(template -> template.isBase(firmware)).count(),
                (int) templates.stream().filter(template -> template.isCompatible(firmware)).count(),
                newlyBlocked.size(), blockedDefinitions, designatedUseOf(firmware));
    }

    private List<BiosSettingTemplate> templatesOf(BoardBIOS firmware) {
        return templateRepository.findAllByBoardModel_IdOrderByNameAsc(firmware.getBoardModel().getId());
    }

    private Row rowOf(BiosSettingTemplate template, BoardBIOS firmware, Optional<ResolvedBiosRegistry> opened,
                      Map<Long, Long> definitions, Function<BoardBIOS, Optional<ResolvedBiosRegistry>> materials) {
        int mismatches = opened.map(read -> policy.mismatchesAgainst(template.getValues(), read).size()).orElse(0);
        List<String> mismatchedCompatibles = template.getCompatibleFirmwares().stream()
                .filter(kept -> !kept.getId().equals(firmware.getId()))
                .filter(kept -> policy.isMismatchedCompatible(template.getValues(), kept, materials))
                .map(BoardBIOS::getVersion)
                .toList();
        return new Row(template.getId(), template.getName(), relationOf(template, firmware, opened.isPresent(), mismatches),
                mismatches, definitions.getOrDefault(template.getId(), 0L), mismatchedCompatibles,
                COPY_URL.formatted(template.getId()));
    }

    private static BiosApprovalTemplateRelation relationOf(BiosSettingTemplate template, BoardBIOS firmware,
                                                           boolean readable, int mismatches) {
        if (template.isBase(firmware)) {
            return BiosApprovalTemplateRelation.BASE;
        }
        if (template.isCompatible(firmware)) {
            return BiosApprovalTemplateRelation.COMPATIBLE;
        }
        if (!readable) {
            return BiosApprovalTemplateRelation.UNJUDGED;
        }
        return mismatches == 0 ? BiosApprovalTemplateRelation.ADDABLE : BiosApprovalTemplateRelation.MISMATCHED;
    }

    private static boolean declares(BiosSettingTemplate template, BoardBIOS firmware) {
        return template.isBase(firmware) || template.isCompatible(firmware);
    }

    /**
     * 템플릿마다, 이 펌웨어를 더하면 같은 정의서 안의 다른 템플릿과 선언이 겹치는 정의서 수(U10 Q7). 겹칠 수 있는 템플릿은
     * 이 펌웨어를 더할 수 있는 것과 이미 선언한 것이다. 더할 수 있는 템플릿 둘이 한 정의서에 있으면 어느 쪽을 더할지 운영자가 정한다.
     */
    private Map<Long, Long> overlapCountsOf(List<BiosSettingTemplate> templates, List<Row> rows) {
        Set<Long> risky = rows.stream()
                .filter(row -> row.addable() || row.relation().declared())
                .map(Row::templateId)
                .collect(Collectors.toSet());
        Map<Long, Set<Long>> byDefinition = templatesByDefinition(templates);
        Map<Long, Long> counts = new HashMap<>();
        byDefinition.values().stream()
                .filter(chosen -> chosen.stream().filter(risky::contains).count() > 1)
                .forEach(chosen -> chosen.stream().filter(risky::contains)
                        .forEach(templateId -> counts.merge(templateId, 1L, Long::sum)));
        return counts;
    }

    /** 승인을 취소하면 막히는 정의서 수. 이 펌웨어를 선언한 템플릿은 있는데 다음 굽기 목표를 선언한 템플릿이 없는 정의서다(U10). */
    private long blockedDefinitionCount(List<BiosSettingTemplate> templates, BoardBIOS firmware, BoardBIOS next) {
        Map<Long, BiosSettingTemplate> byId = templates.stream()
                .collect(Collectors.toMap(BiosSettingTemplate::getId, template -> template));
        return templatesByDefinition(templates).values().stream()
                .filter(chosen -> chosen.stream().map(byId::get).anyMatch(template -> declares(template, firmware)))
                .filter(chosen -> chosen.stream().map(byId::get).noneMatch(template -> declares(template, next)))
                .count();
    }

    /** 정의서마다 그 정의서가 고른 이 메인보드의 템플릿 id. */
    private Map<Long, Set<Long>> templatesByDefinition(List<BiosSettingTemplate> templates) {
        if (templates.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = templates.stream().map(BiosSettingTemplate::getId).toList();
        Map<Long, Set<Long>> byDefinition = new HashMap<>();
        definitionRepository.findDefinitionTemplatePairs(ids)
                .forEach(row -> byDefinition.computeIfAbsent((Long) row[0], id -> new HashSet<>()).add((Long) row[1]));
        return byDefinition;
    }

    /** 템플릿마다 그것을 고른 세팅 정의서 수. 쓰는 정의서가 없는 템플릿은 맵에 없다. */
    private Map<Long, Long> definitionCountsOf(List<BiosSettingTemplate> templates) {
        if (templates.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = templates.stream().map(BiosSettingTemplate::getId).toList();
        return definitionRepository.countDefinitionsReferencingTemplates(ids).stream()
                .collect(Collectors.toMap(row -> (Long) row[0], row -> (Long) row[1]));
    }

    /** 사용 깊이를 펌웨어 관리 쪽의 꼴로 옮긴다. 펌웨어 관리가 프로비저닝의 타입을 알지 않게 한다. */
    private BiosFirmwareDesignatedUse designatedUseOf(BoardBIOS firmware) {
        ResourceKey key = new ResourceKey(ResourceType.BIOS_BUNDLE, firmware.getId());
        return switch (usageQuery.levelsOf(List.of(key)).get(key)) {
            case NONE -> BiosFirmwareDesignatedUse.NONE;
            case DEFINED -> BiosFirmwareDesignatedUse.DEFINED;
            case ASSIGNED -> BiosFirmwareDesignatedUse.ASSIGNED;
            case RUNNING -> BiosFirmwareDesignatedUse.RUNNING;
        };
    }
}
