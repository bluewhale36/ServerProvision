package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.provisioning.biossetting.BiosSettingTemplateUsageChecker;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse.CompatibleFirmware;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse.Entry;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse.Group;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateDetailResponse.StaleEntry;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateEditViewResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateSummaryResponse;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import com.example.serverprovision.provisioning.dto.response.BiosSetupPageResponse;
import com.example.serverprovision.provisioning.service.BiosRedfishPayloadAssembler;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 이미 있는 BIOS 세팅 템플릿의 조회. 목록, 상세, 수정 편집 화면이다.
 * 화면은 그 템플릿의 기준 펌웨어의 자료로 그리고, 기준 펌웨어를 쓸 수 없으면 상세는 저장한 값을 원래 값 그대로 보인다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class BiosSettingTemplateQueryService {

    private final BiosSettingTemplateRepository repository;
    private final BiosSettingTemplateUsageChecker usageChecker;
    private final BiosRepository biosRepository;
    private final BiosRegistryResolver registryResolver;
    private final BiosTemplateFirmwarePolicy policy;
    private final BiosRedfishPayloadAssembler assembler;
    private final ObjectMapper objectMapper;

    public List<BiosSettingTemplateSummaryResponse> findAll() {
        // 최근에 만든 템플릿이 맨 위(U9 CP7, 다른 조회 화면과 같은 기본 정렬).
        List<BiosSettingTemplate> templates =
                repository.findAll(Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Map<Long, BiosTemplateFirmwareLabeler> labelerByBoard = new HashMap<>();
        return templates.stream()
                .map(template -> BiosSettingTemplateSummaryResponse.from(template,
                        labelerByBoard.computeIfAbsent(template.getBoardModel().getId(), this::labelerOf)
                                .label(template.getBaseBios()),
                        usageChecker.isInUse(template.getId())))
                .toList();
    }

    /** 수정 편집 화면. 작성과 같은 화면에 저장한 값을 선택 칸에 채운다. 기준 펌웨어를 쓸 수 없으면 404 다. */
    public BiosSettingTemplateEditViewResponse editorViewFor(Long id) {
        BiosSettingTemplate template = findTemplate(id);
        BoardBIOS base = template.getBaseBios();
        // 상세의 [수정] 이 같은 판정으로 먼저 막으므로 주소를 직접 넣었을 때만 닿는다
        policy.eligibilityBlock(base).ifPresent(block -> {
            throw BiosCatalogNotFoundException.baseUnusable(block);
        });
        ResolvedBiosRegistry resolved = registryResolver.resolve(base);
        BiosSetupPageResponse bios = BiosSetupPageResponse.of(
                resolved.menu(), attr -> attr.type().templatable(), toFormValues(template));
        return new BiosSettingTemplateEditViewResponse(
                template.getId(), template.getName(), template.getDescription(),
                template.getBoardModel().getId(), template.getBoardModel().getModelName(),
                labelerOf(template.getBoardModel().getId()).label(base), resolved.registryOriginBadge(),
                rankOrdered(template).stream().map(BoardBIOS::getId).toList(),
                bios);
    }

    /** 상세. 저장한 값을 기준 펌웨어의 속성 JSON 과 맞춰 메뉴 경로별로 묶고, 실행 때 보낼 Redfish 요청을 조립한다. */
    public BiosSettingTemplateDetailResponse findDetail(Long id) {
        BiosSettingTemplate template = findTemplate(id);
        BoardBIOS base = template.getBaseBios();
        Optional<BiosTemplateFirmwareBlock> baseBlock = policy.eligibilityBlock(base);
        // 기준 펌웨어를 쓸 수 없으면 그 자료로 그리지 않는다. 승인이 풀린 펌웨어의 자료는 바뀔 수 있다
        ResolvedBiosRegistry resolved = baseBlock.isPresent() ? null : registryResolver.resolve(base);
        Map<BiosAttributeName, BiosAttribute> registry = resolved == null ? Map.of() : resolved.registry();

        Rendered rendered = render(template, registry, resolved != null);
        BiosTemplateFirmwareLabeler labeler = labelerOf(template.getBoardModel().getId());
        return new BiosSettingTemplateDetailResponse(
                template.getId(), template.getName(), template.getDescription(),
                template.getBoardModel().getId(), template.getBoardModel().getModelName(),
                labeler.label(base), resolved == null ? null : resolved.registryOriginBadge(),
                rankOrdered(template).stream().map(firmware -> compatibleOf(template, firmware, labeler)).toList(),
                usageChecker.isInUse(template.getId()),
                template.getCreatedAt(), template.getUpdatedAt(),
                baseBlock.map(BiosTemplateFirmwareBlock::baseMessage).orElse(null),
                rendered.groups(), rendered.stale(),
                buildRedfishPreview(template, rendered.resetRequired()));
    }

    /* ─────────────────────────── 내부 조립 ─────────────────────────── */

    private BiosSettingTemplate findTemplate(Long id) {
        return repository.findById(id).orElseThrow(() -> new BiosSettingTemplateNotFoundException(id));
    }

    private BiosTemplateFirmwareLabeler labelerOf(Long boardModelId) {
        return BiosTemplateFirmwareLabeler.of(
                biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(boardModelId));
    }

    /** 호환 펌웨어를 순위 순으로. 집합은 읽는 순서가 정해져 있지 않다. */
    private static List<BoardBIOS> rankOrdered(BiosSettingTemplate template) {
        return template.getCompatibleFirmwares().stream()
                .sorted(Comparator.comparingInt(BoardBIOS::getVersionRank))
                .toList();
    }

    /** 호환 펌웨어 하나와 불일치 표지. 승인되지 않았거나 휴지통에 있는 펌웨어는 대 보지 않는다. */
    private CompatibleFirmware compatibleOf(BiosSettingTemplate template, BoardBIOS firmware,
                                           BiosTemplateFirmwareLabeler labeler) {
        boolean mismatched = policy.eligibilityBlock(firmware).isEmpty()
                && !policy.mismatches(template.getValues(), firmware).isEmpty();
        return new CompatibleFirmware(labeler.label(firmware), mismatched);
    }

    /**
     * 저장한 값을 메뉴 경로별 묶음과 어긋난 값으로 가른다. 어긋남은 할당 차단, BIOS 설정 직전 대조와 같은 규칙이 정한다.
     *
     * @param judged 기준 펌웨어의 자료로 대 볼 수 있는가. 아니면 값 전부를 사유 없이 원래 값 그대로 보인다
     */
    private Rendered render(BiosSettingTemplate template, Map<BiosAttributeName, BiosAttribute> registry, boolean judged) {
        Map<BiosAttributeName, BiosStaleValue> staleByName = new LinkedHashMap<>();
        if (judged) {
            template.staleAgainst(registry).forEach(value -> staleByName.put(value.name(), value));
        }
        List<StaleEntry> stale = new ArrayList<>();
        Map<String, List<Entry>> groups = new LinkedHashMap<>();   // 메뉴 경로별, 처음 나온 순서
        boolean resetRequired = false;
        for (Map.Entry<BiosAttributeName, BiosAttributeValue> e : template.getValues().entries().entrySet()) {
            String raw = String.valueOf(e.getValue().jsonValue());
            BiosAttribute attr = registry.get(e.getKey());
            BiosStaleValue staleValue = staleByName.get(e.getKey());
            if (attr == null || staleValue != null) {
                stale.add(new StaleEntry(e.getKey().value(), raw, staleValue == null ? null : staleValue.detail()));
                continue;
            }
            groups.computeIfAbsent(groupPath(attr), k -> new ArrayList<>()).add(entryOf(attr, raw));
            resetRequired |= attr.resetRequired();
        }
        List<Group> grouped = groups.entrySet().stream()
                .map(g -> new Group(g.getKey(), List.copyOf(g.getValue())))
                .toList();
        return new Rendered(grouped, List.copyOf(stale), resetRequired);
    }

    private record Rendered(List<Group> groups, List<StaleEntry> stale, boolean resetRequired) {
    }

    private Entry entryOf(BiosAttribute attr, String raw) {
        return new Entry(
                attr.name().value(),
                attr.trimmedDisplayName(),
                attr.type().widgetKind(),
                displayOf(attr, attr.defaultValue()),
                attr.defaultValue(),
                displayOf(attr, raw),
                raw,
                attr.resetRequired());
    }

    private Map<BiosAttributeName, String> toFormValues(BiosSettingTemplate template) {
        Map<BiosAttributeName, String> form = new LinkedHashMap<>();
        template.getValues().entries().forEach((name, value) -> form.put(name, String.valueOf(value.jsonValue())));
        return form;
    }

    // MenuPath 가 비어있는 속성(이론상 예외)은 보드 최상위로 묶는다.
    private String groupPath(BiosAttribute attr) {
        return attr.menuPath() == null || attr.menuPath().isBlank() ? "(경로 미지정)" : attr.menuPath();
    }

    // ENUMERATION 은 옵션 표시명(valueDisplayName)으로, 그 외는 원시 값 그대로.
    private String displayOf(BiosAttribute attr, String raw) {
        if (raw == null) {
            return null;
        }
        if (attr.type() == BiosAttributeType.ENUMERATION) {
            for (BiosEnumOption option : attr.options()) {
                if (option.valueName().equals(raw)) {
                    return option.valueDisplayName();
                }
            }
        }
        return raw;
    }

    private BiosSettingTemplateDetailResponse.RedfishPreview buildRedfishPreview(
            BiosSettingTemplate template, boolean resetRequired) {
        Map<String, Object> attributes = assembler.assembleAttributes(template.getValues().entries());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("Attributes", attributes);
        return new BiosSettingTemplateDetailResponse.RedfishPreview(
                BiosRedfishPayloadAssembler.BIOS_SETTINGS_METHOD,
                BiosRedfishPayloadAssembler.BIOS_SETTINGS_TARGET,
                objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(body),
                resetRequired,
                BiosRedfishPayloadAssembler.RESET_TARGET,
                "{\"ResetType\": \"" + BiosRedfishPayloadAssembler.RESET_TYPE + "\"}");
    }
}
