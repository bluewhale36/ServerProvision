package com.example.serverprovision.provisioning.setting.service;

import com.example.serverprovision.management.bios.BoardBiosCatalog;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.setting.dto.request.BiosTemplatePickerRequest;
import com.example.serverprovision.provisioning.setting.dto.response.BiosTemplatePickerResponse;
import com.example.serverprovision.provisioning.setting.enums.BiosTemplateTargetRelation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 정의서 폼의 BIOS 세팅 템플릿 조회 창(U12). 폼에서 고른 메인보드의 템플릿을 줄로 내고, 줄마다 구울 BIOS 펌웨어와의 관계를 판정한다.
 *
 * <p>보드 하나에 버전을 지정했으면 그 버전을 선언하지 않은 줄은 고를 수 없다. 판정은 저장 가드(BasicSettingReferenceInspector)와
 * 같은 {@link BiosTemplateFirmwarePolicy#pinnedBlockReason} 이다. '최신 버전' 이면 지금 굽기 목표를 선언했는지 배지만 단다.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BiosTemplatePickerService {

    private final BiosSettingTemplateRepository templateRepository;
    private final BoardModelRepository boardModelRepository;
    private final BiosRepository biosRepository;
    private final BiosTemplateFirmwarePolicy firmwarePolicy;

    public BiosTemplatePickerResponse find(BiosTemplatePickerRequest query) {
        Optional<BoardBIOS> pinned = query.pinned().flatMap(biosRepository::findById);
        List<BiosTemplatePickerResponse.BoardChip> chips = query.boardIds().stream()
                .flatMap(id -> boardModelRepository.findByIdAndIsDeletedFalse(id).stream())
                .map(board -> new BiosTemplatePickerResponse.BoardChip(board.getId(), board.getModelName()))
                .toList();
        List<BiosTemplatePickerResponse.Row> rows = chips.stream()
                .filter(chip -> query.shows(chip.id()))
                .flatMap(chip -> rowsOf(chip, pinned, query).stream())
                .toList();
        return new BiosTemplatePickerResponse(pinned.map(BoardBIOS::getVersion).orElse(null), chips, rows);
    }

    private List<BiosTemplatePickerResponse.Row> rowsOf(BiosTemplatePickerResponse.BoardChip board,
                                                       Optional<BoardBIOS> pinned, BiosTemplatePickerRequest query) {
        Optional<BoardBIOS> latest = BoardBiosCatalog.latestUsable(
                biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(board.id()));
        return templateRepository.findAllByBoardModel_IdOrderByNameAsc(board.id()).stream()
                .filter(template -> query.matchesName(template.getName()))
                .map(template -> rowOf(template, board, pinned, latest))
                .toList();
    }

    private BiosTemplatePickerResponse.Row rowOf(BiosSettingTemplate template, BiosTemplatePickerResponse.BoardChip board,
                                                Optional<BoardBIOS> pinned, Optional<BoardBIOS> latest) {
        String blockReason = pinned.flatMap(bios -> firmwarePolicy.pinnedBlockReason(template, bios)).orElse(null);
        Long latestId = latest.map(BoardBIOS::getId).orElse(null);
        return new BiosTemplatePickerResponse.Row(
                template.getId(), template.getName(), board.id(), board.name(),
                labeled(template.getBaseBios(), latestId),
                template.getCompatibleFirmwares().stream()
                        .sorted(Comparator.comparingInt(BoardBIOS::getVersionRank))
                        .map(firmware -> labeled(firmware, latestId))
                        .toList(),
                List.copyOf(template.declaredFirmwareIds()),
                relationOf(template, pinned, latest, blockReason),
                blockReason);
    }

    /** 템플릿 화면과 같은 표지(최신 · 미검증 · 비활성 · 사용 중단). '최신' 은 그 메인보드의 지금 굽기 목표다. */
    private static BiosTemplateFirmwareResponse labeled(BoardBIOS firmware, Long latestId) {
        return BiosTemplateFirmwareResponse.of(firmware, firmware.getId().equals(latestId));
    }

    private static BiosTemplateTargetRelation relationOf(BiosSettingTemplate template, Optional<BoardBIOS> pinned,
                                                         Optional<BoardBIOS> latest, String blockReason) {
        if (pinned.isPresent()) {
            return blockReason == null ? BiosTemplateTargetRelation.PINNED_DECLARED : BiosTemplateTargetRelation.PINNED_UNDECLARED;
        }
        return latest.map(target -> template.declares(target.getId())
                        ? BiosTemplateTargetRelation.LATEST_DECLARED
                        : BiosTemplateTargetRelation.LATEST_UNDECLARED)
                .orElse(BiosTemplateTargetRelation.NO_TARGET);
    }
}
