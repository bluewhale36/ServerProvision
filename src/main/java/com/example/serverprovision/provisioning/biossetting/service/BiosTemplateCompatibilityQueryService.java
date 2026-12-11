package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.provisioning.biossetting.dto.request.BiosTemplateCompatibilityRequest;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse.Difference;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse.Mismatch;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateCompatibilityResponse.Row;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.enums.BiosRegistryDifferenceKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosFirmwareCompatibility;
import com.example.serverprovision.provisioning.biossetting.vo.BiosRegistryDifference;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 수정 화면의 판정 미리 보기. 아직 저장하지 않은 값과 호환 목록으로, 그 메인보드의 펌웨어마다 불일치와 차이를 낸다.
 * 저장하지 않는다. 판정은 저장 가드와 같은 {@link BiosTemplateFirmwarePolicy} 가 하므로 화면의 비활성 조건과 서버 거절이 같다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class BiosTemplateCompatibilityQueryService {

    private static final String MISMATCHED_ADD_BLOCK = "값이 맞지 않는 펌웨어는 호환으로 추가할 수 없습니다.";

    private final BiosSettingTemplateRepository repository;
    private final BiosRepository biosRepository;
    private final BiosRegistryResolver registryResolver;
    private final BiosTemplateFirmwarePolicy policy;
    private final BiosTemplateValueCoercer coercer;

    public BiosTemplateCompatibilityResponse preview(Long templateId, BiosTemplateCompatibilityRequest request) {
        BiosSettingTemplate template = repository.findById(templateId)
                .orElseThrow(() -> new BiosSettingTemplateNotFoundException(templateId));
        BoardBIOS base = template.getBaseBios();
        policy.eligibilityBlock(base).ifPresent(block -> {
            throw BiosCatalogNotFoundException.baseUnusable(block);
        });
        ResolvedBiosRegistry baseRegistry = registryResolver.resolve(base);
        Optional<BiosSettingValues> values = coercer.coerceIfAny(baseRegistry.menu(), request.attributes());
        Set<Long> listedIds = Set.copyOf(request.compatibleBiosIds());

        List<BoardBIOS> live = biosRepository
                .findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(template.getBoardModel().getId());
        BiosTemplateFirmwareLabeler labeler = BiosTemplateFirmwareLabeler.of(live);
        List<Row> rows = new ArrayList<>();
        List<String> saveBlockReasons = new ArrayList<>();
        for (BoardBIOS firmware : candidatesOf(template, live)) {
            Row row = rowOf(baseRegistry, values, firmware, listedIds.contains(firmware.getId()), labeler);
            rows.add(row);
            if (row.listed() && !row.mismatches().isEmpty()) {
                saveBlockReasons.add(policy.mismatchReason(firmware));
            }
        }
        return new BiosTemplateCompatibilityResponse(List.copyOf(rows), List.copyOf(saveBlockReasons));
    }

    /**
     * 표에 올릴 펌웨어. 그 메인보드의 휴지통이 아닌 다른 펌웨어 전부와, 이미 호환으로 둔 펌웨어다.
     * 호환으로 둔 펌웨어는 휴지통에 가도 목록에 남아 있으므로 함께 보인다.
     */
    private static List<BoardBIOS> candidatesOf(BiosSettingTemplate template, List<BoardBIOS> live) {
        List<BoardBIOS> candidates = new ArrayList<>(live.stream().filter(firmware -> !template.isBase(firmware)).toList());
        template.getCompatibleFirmwares().stream()
                .filter(BoardBIOS::isDeleted)
                .sorted(Comparator.comparingInt(BoardBIOS::getVersionRank))
                .forEach(candidates::add);
        return candidates;
    }

    private Row rowOf(ResolvedBiosRegistry baseRegistry, Optional<BiosSettingValues> values, BoardBIOS firmware,
                      boolean listed, BiosTemplateFirmwareLabeler labeler) {
        Optional<BiosTemplateFirmwareBlock> block = policy.eligibilityBlock(firmware);
        if (block.isPresent()) {
            // 승인되지 않았거나 휴지통에 있는 펌웨어는 그 자료로 대 보지 않는다. 목록에 남아 있으면 제거만 할 수 있다
            return new Row(labeler.label(firmware), listed, false, List.of(), List.of(), false,
                    listed ? null : block.get().message());
        }
        BiosFirmwareCompatibility result = policy.compatibilityOf(baseRegistry.registry(), values, firmware);
        boolean firmwareOnly = result.differences().stream()
                .anyMatch(difference -> difference.kind() == BiosRegistryDifferenceKind.ONLY_IN_FIRMWARE);
        return new Row(labeler.label(firmware), listed, true,
                result.mismatches().stream().map(stale -> mismatchOf(baseRegistry, stale)).toList(),
                result.differences().stream().map(BiosTemplateCompatibilityQueryService::differenceOf).toList(),
                firmwareOnly,
                listed || result.compatible() ? null : MISMATCHED_ADD_BLOCK);
    }

    /** 불일치 한 줄. 화면 이름은 기준 펌웨어의 것이다. 템플릿이 바꾸는 속성은 기준 펌웨어에 있다. */
    private static Mismatch mismatchOf(ResolvedBiosRegistry baseRegistry, BiosStaleValue stale) {
        BiosAttribute attr = baseRegistry.registry().get(stale.name());
        return new Mismatch(stale.name().value(), attr == null ? stale.name().value() : attr.trimmedDisplayName(),
                stale.detail());
    }

    private static Difference differenceOf(BiosRegistryDifference difference) {
        return new Difference(difference.kind().label(), difference.name().value(), difference.displayName(),
                difference.baseValue(), difference.firmwareValue());
    }
}
