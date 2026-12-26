package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateStaleException;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.provisioning.biossetting.BiosSettingTemplateUsageChecker;
import com.example.serverprovision.provisioning.biossetting.dto.request.BiosSettingTemplateCreateRequest;
import com.example.serverprovision.provisioning.biossetting.dto.request.BiosSettingTemplateUpdateRequest;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosSettingTemplateSummaryResponse;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateInUseException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosTemplateFirmwareRejectedException;
import com.example.serverprovision.provisioning.biossetting.exception.DuplicateBiosSettingTemplateNameException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * BIOS 세팅 템플릿 쓰기. 값의 검증은 기준 펌웨어의 자료로 하고, 펌웨어에 관한 판정은 {@link BiosTemplateFirmwarePolicy} 에 묻는다.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class BiosSettingTemplateCommandService {

    private final BiosSettingTemplateRepository repository;
    private final BiosRepository biosRepository;
    private final BiosRegistryResolver registryResolver;
    private final BiosTemplateFirmwarePolicy policy;
    private final BiosTemplateValueCoercer coercer;
    private final BiosSettingTemplateUsageChecker usageChecker;
    private final BiosSettingTemplateDeletePolicy deletePolicy;

    /** 작성. 고른 펌웨어가 기준이 되고 메인보드는 그 펌웨어의 메인보드로 정해진다. */
    public BiosSettingTemplateSummaryResponse create(BiosSettingTemplateCreateRequest request) {
        String name = request.name().trim();
        if (repository.existsByName(name)) {
            throw new DuplicateBiosSettingTemplateNameException(name);
        }
        BoardBIOS base = biosRepository.findById(request.baseBiosId())
                .orElseThrow(() -> new BiosNotFoundException(null, request.baseBiosId()));
        policy.eligibilityBlock(base).ifPresent(block -> {
            throw BiosTemplateFirmwareRejectedException.ineligible(base.getVersion(), block);
        });
        BiosSettingValues values = coercer.coerce(registryResolver.resolve(base).menu(), request.attributes());

        BiosSettingTemplate saved = repository.save(BiosSettingTemplate.builder()
                .name(name)
                .description(request.description())
                .baseBios(base)
                .values(values)
                .build());
        return summaryOf(saved, false); // 방금 만든 템플릿은 쓰는 정의서가 없다
    }

    /** 수정. 값과 호환 펌웨어 목록을 함께 바꾼다. 기준 펌웨어를 쓸 수 없게 된 템플릿은 수정할 수 없다. */
    public BiosSettingTemplateSummaryResponse update(Long id, BiosSettingTemplateUpdateRequest request) {
        BiosSettingTemplate template = repository.findById(id)
                .orElseThrow(() -> new BiosSettingTemplateNotFoundException(id));
        // 화면을 연 뒤 다른 저장이나 승인 창의 호환 추가가 있었으면 그대로 저장할 때 그 변경을 덮는다
        if (!request.version().equals(template.getVersion())) {
            throw new BiosSettingTemplateStaleException();
        }
        String name = request.name().trim();
        if (repository.existsByNameAndIdNot(name, id)) {
            throw new DuplicateBiosSettingTemplateNameException(name);
        }
        BoardBIOS base = template.getBaseBios();
        policy.eligibilityBlock(base).ifPresent(block -> {
            throw BiosCatalogNotFoundException.baseUnusable(block);
        });
        BiosSettingValues values = coercer.coerce(registryResolver.resolve(base).menu(), request.attributes());

        template.update(name, request.description(), values, compatibleOf(template, values, request.compatibleBiosIds()));
        return summaryOf(template, usageChecker.isInUse(template.getId()));
    }

    /** 삭제. 쓰이고 있는 템플릿은 409 로 거절한다. 화면이 같은 사유로 버튼을 먼저 막는다. */
    public void delete(Long id) {
        deletePolicy.blockReason(id).ifPresent(reason -> {
            throw new BiosSettingTemplateInUseException(reason);
        });
        BiosSettingTemplate template = repository.findById(id)
                .orElseThrow(() -> new BiosSettingTemplateNotFoundException(id));
        repository.delete(template);
    }

    /** 요청의 호환 목록을 펌웨어로 바꾼다. 다른 메인보드의 펌웨어는 없는 것으로 본다. */
    private Set<BoardBIOS> compatibleOf(BiosSettingTemplate template, BiosSettingValues values, List<Long> biosIds) {
        Long boardId = template.getBoardModel().getId();
        Set<BoardBIOS> compatible = new LinkedHashSet<>();
        for (Long biosId : biosIds) {
            BoardBIOS firmware = biosRepository.findByIdAndBoardModel_Id(biosId, boardId)
                    .orElseThrow(() -> new BiosNotFoundException(boardId, biosId));
            requireCompatible(template, values, firmware);
            compatible.add(firmware);
        }
        return compatible;
    }

    private void requireCompatible(BiosSettingTemplate template, BiosSettingValues values, BoardBIOS firmware) {
        if (template.isBase(firmware)) {
            throw BiosTemplateFirmwareRejectedException.baseAsCompatible();
        }
        Optional<BiosTemplateFirmwareBlock> block = policy.eligibilityBlock(firmware);
        if (block.isPresent()) {
            // 이미 호환이던 펌웨어는 승인이 취소되거나 휴지통에 가도 목록에 남는다. 새로 더하는 것만 막는다
            if (!template.isCompatible(firmware)) {
                throw BiosTemplateFirmwareRejectedException.ineligible(firmware.getVersion(), block.get());
            }
            return;
        }
        if (!policy.mismatches(values, firmware).isEmpty()) {
            throw BiosTemplateFirmwareRejectedException.mismatched(policy.mismatchReason(firmware));
        }
    }

    /** 응답의 기준 펌웨어에는 굽기 목표 표지를 붙이지 않는다. 화면은 이 응답으로 이동만 한다. */
    private static BiosSettingTemplateSummaryResponse summaryOf(BiosSettingTemplate template, boolean inUse) {
        return BiosSettingTemplateSummaryResponse.from(template,
                BiosTemplateFirmwareResponse.of(template.getBaseBios(), false), inUse);
    }
}
