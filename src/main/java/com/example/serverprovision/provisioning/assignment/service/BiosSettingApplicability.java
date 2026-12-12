package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.provisioning.assignment.entity.AssignedProcessSnapshot;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.TemplateChoice;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.SettingSaveRequest;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 정의서의 BIOS 설정을 그 서버에 적용할 수 있는지의 판정 한 곳. 할당 가드와 할당 창, 개시 버튼과 개시 가드, 굽기 해석이 함께 부른다.
 * 판정할 펌웨어는 굽기 해석이 고른 BIOS 펌웨어 하나다. 서버 보드의 템플릿 가운데 그 펌웨어를 기준이나 호환으로 둔 것이 정확히
 * 하나여야 하고(U10), 그 템플릿의 값이 그 펌웨어에 맞아야 한다. 템플릿과 펌웨어 사이의 사실은 {@link BiosTemplateFirmwarePolicy} 가 낸다.
 */
@Component
@RequiredArgsConstructor
public class BiosSettingApplicability {

    static final String TEMPLATE_GONE = "할당된 BIOS 세팅 템플릿이 삭제되어 호환을 확인할 수 없습니다. 정의서를 다시 할당해야 합니다.";

    private final SettingDefinitionRepository definitionRepository;
    private final SettingAssignmentSnapshotRepository assignmentRepository;
    private final GuestServerDetailRepository guestServerDetailRepository;
    private final BiosSettingTemplateRepository templateRepository;
    private final BiosRepository biosRepository;
    private final FirmwareResolver firmwareResolver;
    private final BiosTemplateFirmwarePolicy policy;

    /**
     * 할당 판정. 그 메인보드 몫의 템플릿이 없으면 볼 것이 없고, 구울 BIOS 펌웨어가 아직 정해지지 않으면 통과시킨다.
     * 구울 수 없는 것은 자원의 상태라 개시에서 막는다.
     */
    @Transactional(readOnly = true)
    public Optional<String> assignBlockReason(Long definitionId, Long serverBoardModelId) {
        if (definitionId == null || serverBoardModelId == null) {
            return Optional.empty();
        }
        return definitionRepository.findById(definitionId)
                .flatMap(definition -> resolveAndJudge(Moment.ASSIGN, firmwareStepOf(definition), serverBoardModelId,
                        liveValuesOf(definition, serverBoardModelId)));
    }

    /**
     * 개시 판정. 아직 개시하지 않은 할당에만 돈다. 선언은 지금의 템플릿에서 읽고, 값은 할당할 때 복사해 둔 것을 쓴다.
     * 템플릿에 호환 펌웨어를 추가하면 다시 할당하지 않아도 풀린다.
     */
    @Transactional(readOnly = true)
    public Optional<String> startBlockReason(UUID guestServerId) {
        Optional<SettingAssignmentSnapshot> assignment = assignmentRepository
                .findByGuestServer_IdAndSupersededAtIsNull(guestServerId)
                .filter(snapshot -> !snapshot.isConsumed());
        Optional<Long> boardModelId = guestServerDetailRepository.findByServerIdWithBoardModel(guestServerId)
                .map(detail -> detail.getBoardModel().getId());
        if (assignment.isEmpty() || boardModelId.isEmpty()) {
            return Optional.empty();
        }
        return resolveAndJudge(Moment.START, assignment.get().processRequestOf(BasicUpdateRequest.class), boardModelId.get(),
                frozenValuesOf(assignment.get(), boardModelId.get()));
    }

    /**
     * 굽기 해석에 얹는 판정. 개시 전의 할당이면 개시 판정과 같은 문장을, 개시한 뒤면 굽기 직전의 문장을 낸다.
     * 사유가 있으면 굽기 해석은 BIOS 굽기를 건너뛰지 않고 막는다.
     *
     * @param bios 굽기 해석이 방금 낸 BIOS 쪽 결과. 여기서 다시 해석하지 않는다
     */
    @Transactional(readOnly = true)
    public Optional<String> flashBlockReason(SettingAssignmentSnapshot assignment, Long boardModelId, AxisResolution bios) {
        Moment moment = assignment.isConsumed() ? Moment.FLASH : Moment.START;
        return judge(moment, Optional.of(bios), frozenValuesOf(assignment, boardModelId));
    }

    /** 할당과 개시의 진입. 볼 값이 있을 때만 굽기 해석을 돌려 판정에 넘긴다. */
    private Optional<String> resolveAndJudge(Moment moment, Optional<BasicUpdateRequest> firmwareStep, Long boardModelId,
                                             List<AppliedValues> applied) {
        if (applied.isEmpty()) {
            return Optional.empty();
        }
        return judge(moment, firmwareStep.map(step -> firmwareResolver.resolve(step, boardModelId).bios()), applied);
    }

    /**
     * 펌웨어 업데이트 단계, 구울 수 있는가, 템플릿의 순서로 보고 처음 걸리는 사유 하나를 낸다.
     *
     * @param bios 굽기 해석의 BIOS 쪽 결과. 펌웨어 업데이트 단계가 없으면 비어 있다
     */
    private Optional<String> judge(Moment moment, Optional<AxisResolution> bios, List<AppliedValues> applied) {
        if (applied.isEmpty()) {
            return Optional.empty();
        }
        if (bios.isEmpty()) {
            return moment.noFirmwareStep();
        }
        if (!bios.get().isSelected()) {
            return moment.notFlashable(bios.get().reason());
        }
        Optional<BoardBIOS> target = biosRepository.findById(bios.get().firmwareId());
        if (target.isEmpty()) {
            return moment.notFlashable(FirmwareAxisReason.REFERENCE_GONE);   // 고른 직후에 지워진 경합이다
        }
        return chooseAndJudge(moment, applied, target.get());
    }

    /**
     * 서버 보드의 템플릿 가운데 목표 펌웨어를 선언한 하나를 골라 그 값만 대 본다(U10 Q5). 선언은 지금의 템플릿에서 읽으므로
     * 호환을 더하면 다시 할당하지 않아도 풀린다. 템플릿 하나라도 영구 삭제됐으면 그 선언을 알 수 없어 막는다.
     */
    private Optional<String> chooseAndJudge(Moment moment, List<AppliedValues> applied, BoardBIOS target) {
        List<BiosSettingTemplate> live = templateRepository.findAllById(applied.stream().map(AppliedValues::templateId).toList());
        if (live.size() < applied.stream().map(AppliedValues::templateId).distinct().count()) {
            return Optional.of(moment.templateGone());
        }
        TemplateChoice choice = TemplateChoice.among(live, target.getId());
        if (choice.ambiguous()) {
            return Optional.of(choice.ambiguityReason(target.getVersion()));
        }
        if (choice.none()) {
            return Optional.of(policy.noneDeclaredReason(choice, target, live.getFirst().getBoardModel().getModelName()));
        }
        BiosSettingTemplate chosen = choice.single().orElseThrow();
        BiosSettingValues values = applied.stream()
                .filter(candidate -> candidate.templateId().equals(chosen.getId()))
                .findFirst()
                .map(AppliedValues::values)
                .orElseThrow();
        return moment.templateBlock(policy, chosen, values, target);
    }

    /** 구울 BIOS 펌웨어를 쓸 수 없다는 문장. 개시와 굽기 직전이 함께 쓴다. */
    private static String cannotFlash(FirmwareAxisReason reason) {
        return "BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. " + reason.getCause();
    }

    private static Optional<BasicUpdateRequest> firmwareStepOf(SettingDefinition definition) {
        return definition.getProcesses().stream()
                .map(process -> process.getPayload().request())
                .filter(BasicUpdateRequest.class::isInstance)
                .map(BasicUpdateRequest.class::cast)
                .findFirst();
    }

    /** 정의서가 고른 템플릿 가운데 그 메인보드 것의 지금 값. */
    private List<AppliedValues> liveValuesOf(SettingDefinition definition, Long boardModelId) {
        List<Long> templateIds = definition.getProcesses().stream()
                .map(SettingProcess::getTemplateRefs)
                .flatMap(Collection::stream)
                .distinct()
                .toList();
        return templateRepository.findAllById(templateIds).stream()
                .filter(template -> Objects.equals(template.getBoardModel().getId(), boardModelId))
                .map(template -> new AppliedValues(template.getId(), template.getValues()))
                .toList();
    }

    /** 할당할 때 복사해 둔 값 가운데 그 메인보드 것. */
    private static List<AppliedValues> frozenValuesOf(SettingAssignmentSnapshot assignment, Long boardModelId) {
        return assignment.getProcesses().stream()
                .map(AssignedProcessSnapshot::getFrozenBiosSettings)
                .filter(Objects::nonNull)
                .flatMap(frozen -> frozen.templates().stream())
                .filter(template -> boardModelId.equals(template.boardModelId()))
                .map(template -> new AppliedValues(template.templateId(), template.values()))
                .toList();
    }

    /** 적용할 값 한 벌. 어느 템플릿에서 온 값인지와 함께 든다. */
    private record AppliedValues(Long templateId, BiosSettingValues values) {
    }

    /** 판정하는 때. 문장과, 구울 펌웨어를 쓸 수 없을 때의 처리가 갈린다. */
    private enum Moment {

        ASSIGN {
            @Override
            Optional<String> noFirmwareStep() {
                return Optional.of(SettingSaveRequest.BIOS_SETTING_NEEDS_FIRMWARE_UPDATE);
            }

            @Override
            Optional<String> notFlashable(FirmwareAxisReason reason) {
                return Optional.empty();
            }

            @Override
            String templateGone() {
                return TEMPLATE_GONE;
            }

            @Override
            Optional<String> templateBlock(BiosTemplateFirmwarePolicy policy, BiosSettingTemplate template,
                                           BiosSettingValues values, BoardBIOS target) {
                return policy.applyBlockReason(template, target);
            }
        },

        START {
            @Override
            Optional<String> noFirmwareStep() {
                return Optional.of("할당된 정의서에 펌웨어 업데이트 단계가 없어 BIOS 설정을 적용할 수 없습니다. 펌웨어 업데이트 단계가 있는 정의서를 다시 할당해야 합니다.");
            }

            @Override
            Optional<String> notFlashable(FirmwareAxisReason reason) {
                return Optional.of(cannotFlash(reason));
            }

            @Override
            String templateGone() {
                return TEMPLATE_GONE;
            }

            @Override
            Optional<String> templateBlock(BiosTemplateFirmwarePolicy policy, BiosSettingTemplate template,
                                           BiosSettingValues values, BoardBIOS target) {
                return policy.blockReason(template, values, target, lines ->
                        "할당된 BIOS 설정 값이 구울 BIOS 펌웨어(" + target.getVersion() + ")와 맞지 않아 정의서를 다시 할당해야 합니다: " + lines);
            }
        },

        /** 개시한 뒤, 굽기 직전. 다시 할당할 수 없으므로 문장이 그 말을 하지 않는다. */
        FLASH {
            @Override
            Optional<String> noFirmwareStep() {
                return Optional.empty();   // 굽기 해석은 펌웨어 업데이트 단계가 있을 때만 돈다
            }

            @Override
            Optional<String> notFlashable(FirmwareAxisReason reason) {
                return Optional.of(cannotFlash(reason));
            }

            @Override
            String templateGone() {
                return "할당된 BIOS 세팅 템플릿이 삭제되어 호환을 확인할 수 없습니다.";
            }

            @Override
            Optional<String> templateBlock(BiosTemplateFirmwarePolicy policy, BiosSettingTemplate template,
                                           BiosSettingValues values, BoardBIOS target) {
                return policy.blockReason(template, values, target, lines ->
                        "할당된 BIOS 설정 값이 구울 BIOS 펌웨어(" + target.getVersion() + ")와 맞지 않습니다: " + lines);
            }
        };

        /** 펌웨어 업데이트 단계가 없을 때의 사유. */
        abstract Optional<String> noFirmwareStep();

        /** 구울 BIOS 펌웨어를 쓸 수 없을 때의 사유. 할당은 막지 않으므로 비어 있다. */
        abstract Optional<String> notFlashable(FirmwareAxisReason reason);

        /** 템플릿이 영구 삭제돼 선언을 읽을 수 없을 때의 사유. */
        abstract String templateGone();

        /** 템플릿과 구울 펌웨어 사이의 사유. 할당은 템플릿의 지금 값을, 개시와 굽기 직전은 복사해 둔 값을 본다. */
        abstract Optional<String> templateBlock(BiosTemplateFirmwarePolicy policy, BiosSettingTemplate template,
                                                BiosSettingValues values, BoardBIOS target);
    }
}
