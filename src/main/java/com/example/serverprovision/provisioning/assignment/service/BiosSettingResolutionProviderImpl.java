package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.setting.BiosSettingResolutionProvider;
import com.example.serverprovision.execution.engine.setting.BiosSettingTarget;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.provisioning.assignment.entity.AssignedProcessSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.assignment.vo.FrozenBiosSettings;
import com.example.serverprovision.provisioning.assignment.vo.FrozenBiosSettings.FrozenBiosTemplate;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.biossetting.vo.TemplateChoice;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * BIOS 설정 목표 공급(E3-1 D-3, U10). 활성 스냅샷의 동결 템플릿 가운데 감지 보드의 것에서 <b>실제로 구운 BIOS 펌웨어를 선언한
 * 템플릿 하나</b>를 골라 그 값을 보낸다. 다른 보드나 다른 버전용 템플릿의 속성 키를 PATCH 하면 BMC 가 거절하거나 엉뚱한 속성을 건드린다.
 * 선언(기준 · 호환)은 판정과 같이 지금의 템플릿에서 읽고, 값은 할당할 때 얼린 것을 쓴다.
 */
@Component
@RequiredArgsConstructor
public class BiosSettingResolutionProviderImpl implements BiosSettingResolutionProvider {

    static final String FLASHED_UNKNOWN = "구운 BIOS 펌웨어를 알 수 없어 적용할 BIOS 세팅 템플릿을 정할 수 없습니다.";

    private final SettingAssignmentSnapshotRepository assignmentRepository;
    private final GuestServerDetailRepository guestServerDetailRepository;
    private final ProvisioningHistoryRepository historyRepository;
    private final BiosRepository biosRepository;
    private final BiosSettingTemplateRepository templateRepository;
    private final BiosTemplateFirmwarePolicy policy;

    @Override
    @Transactional(readOnly = true)
    public Optional<BiosSettingTarget> resolveFor(UUID guestServerId) {
        Optional<FrozenBiosSettings> frozen = assignmentRepository
                .findByGuestServer_IdAndSupersededAtIsNull(guestServerId)
                .flatMap(snapshot -> snapshot.getProcesses().stream()
                        .map(AssignedProcessSnapshot::getFrozenBiosSettings)
                        .filter(Objects::nonNull)
                        .findFirst());
        if (frozen.isEmpty()) {
            return Optional.empty();   // 활성 할당이 없거나 정의서에 BIOS 설정이 없다 — 창 밖
        }
        Long boardModelId = guestServerDetailRepository.findByServerIdWithBoardModel(guestServerId)
                .map(detail -> detail.getBoardModel().getId())
                .orElse(null);
        List<FrozenBiosTemplate> boardTemplates = boardModelId == null ? List.of() : frozen.get().templates().stream()
                .filter(template -> boardModelId.equals(template.boardModelId()))
                .toList();
        if (boardTemplates.isEmpty()) {
            return Optional.of(new BiosSettingTarget(Map.of()));   // 감지 보드의 템플릿이 없다 — NO_TARGET
        }
        return Optional.of(targetOf(boardTemplates, flashedBiosOf(guestServerId, boardModelId)));
    }

    /** 구운 펌웨어를 선언한 템플릿 하나의 값. 하나로 정할 수 없으면 실패 사유를 싣는다. */
    private BiosSettingTarget targetOf(List<FrozenBiosTemplate> boardTemplates, Optional<BoardBIOS> flashed) {
        List<BiosSettingTemplate> live = templateRepository.findAllById(boardTemplates.stream().map(FrozenBiosTemplate::templateId).toList());
        if (live.size() < boardTemplates.size()) {
            return BiosSettingTarget.blocked(BiosSettingApplicability.TEMPLATE_GONE);
        }
        if (flashed.isEmpty()) {
            return boardTemplates.size() == 1 ? valuesOf(boardTemplates.getFirst()) : BiosSettingTarget.blocked(FLASHED_UNKNOWN);
        }
        TemplateChoice choice = TemplateChoice.among(live, flashed.get().getId());
        if (choice.ambiguous()) {
            return BiosSettingTarget.blocked(choice.ambiguityReason(flashed.get().getVersion()));
        }
        if (choice.none()) {
            return BiosSettingTarget.blocked(policy.noneDeclaredReason(choice, flashed.get(),
                    live.getFirst().getBoardModel().getModelName()));
        }
        Long chosenId = choice.single().orElseThrow().getId();
        return boardTemplates.stream()
                .filter(template -> template.templateId().equals(chosenId))
                .findFirst()
                .map(BiosSettingResolutionProviderImpl::valuesOf)
                .orElseThrow();
    }

    /**
     * 실제로 구운 BIOS 펌웨어. 굽기 완료로 닫힌 가장 최근 BIOS 굽기 행이 기록한 펌웨어다. 같은 축에 성공으로 남는 전원 차단 사건 행이
     * 있어, 굽기 기록(목표 버전이 있는 행)이고 결과가 굽기 완료인 행만 본다. U10 전에 닫힌 행에는 펌웨어 id 가 없어 그 보드에서
     * 목표 버전이 같은 펌웨어로 찾는다.
     */
    private Optional<BoardBIOS> flashedBiosOf(UUID guestServerId, Long boardModelId) {
        List<ProvisioningHistory> completed = historyRepository.findAllByServerIdOrderByStartedAt(guestServerId).stream()
                .filter(row -> row.getStepCode() == FirmwareAxis.BIOS.getStep())
                .filter(row -> row.getStatus() == ProvisioningStatus.SUCCEEDED)
                .filter(ProvisioningHistory::isFlashRecord)
                .filter(row -> FlashLedger.FLASH_COMPLETED.equals(row.flashFailureReason()))
                .toList();
        if (completed.isEmpty()) {
            return Optional.empty();
        }
        ProvisioningHistory row = completed.getLast();
        Long firmwareId = row.flashFirmwareId();
        if (firmwareId != null) {
            return biosRepository.findById(firmwareId);
        }
        String version = row.flashTargetVersion();
        return biosRepository.findAllByBoardModel_Id(boardModelId).stream()
                .filter(bios -> Objects.equals(bios.getVersion(), version))
                .findFirst();
    }

    private static BiosSettingTarget valuesOf(FrozenBiosTemplate template) {
        Map<String, Object> merged = new LinkedHashMap<>();
        template.values().entries().forEach((name, value) -> merged.put(name.value(), value.jsonValue()));
        return new BiosSettingTarget(merged);
    }
}
