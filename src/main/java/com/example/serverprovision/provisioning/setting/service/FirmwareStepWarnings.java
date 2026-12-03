package com.example.serverprovision.provisioning.setting.service;

import com.example.serverprovision.global.entity.LifecycleEntity;
import com.example.serverprovision.management.bios.BoardBiosCatalog;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bmc.repository.BmcRepository;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.SettingSaveRequest;
import com.example.serverprovision.provisioning.setting.dto.response.ExecutionWarningResponse;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 정의서의 펌웨어 업데이트와 BIOS 설정이 지금의 펌웨어 상태에서 실행될 수 있는지를 정의서 상세의 경고로 낸다. 저장은 막지 않는다.
 * BIOS 설정이 없으면 쓸 펌웨어가 없는 쪽은 실행 때 생략된다. BIOS 설정이 있으면 BIOS 를 구워야 하므로 개시가 막힌다.
 * 쓸 수 있는 BIOS 펌웨어는 승인되고 활성인 것이다. 승인됐지만 비활성인 펌웨어만 있는 메인보드도 여기에 걸리므로 문장이 두 조건을 함께 말한다.
 * 파일의 상태는 보지 않는다. 그것은 서버마다의 개시 판정이 본다.
 */
@Component
@RequiredArgsConstructor
public class FirmwareStepWarnings {

    /** 정의서 폼도 같은 문장을 받아 보인다. */
    public static final String BIOS_NONE_BLOCKS_START =
            "이 보드에 승인되고 활성인 BIOS 펌웨어가 없습니다. BIOS 설정 단계가 있어 개시할 수 없습니다.";
    /** {0} 은 메인보드 이름이다. 보드를 자동 감지로 둔 정의서에서 템플릿의 메인보드마다 본다. 정의서 폼도 이 틀을 받아 쓴다. */
    public static final String BOARD_BIOS_NONE_PATTERN =
            "메인보드({0})에 승인되고 활성인 BIOS 펌웨어가 없습니다. BIOS 설정 단계가 있어 이 메인보드의 서버를 개시할 수 없습니다.";
    static final String BIOS_NONE_SKIPPED = "이 보드에 승인된 BIOS 펌웨어가 없어 실행 시 BIOS 업데이트를 생략합니다.";
    static final String BMC_NONE_SKIPPED = "이 보드에 등록된 BMC 펌웨어가 없어 실행 시 BMC 업데이트를 생략합니다.";
    static final String BIOS_SPECIFIED_UNUSABLE_SKIPPED = "지정한 BIOS 펌웨어를 쓸 수 없어 실행 시 BIOS 업데이트를 생략합니다.";
    static final String BIOS_SPECIFIED_UNUSABLE_BLOCKS_START = "지정한 BIOS 펌웨어를 쓸 수 없습니다. BIOS 설정 단계가 있어 개시할 수 없습니다.";

    private final BiosRepository biosRepository;
    private final BmcRepository bmcRepository;
    private final BiosSettingTemplateRepository templateRepository;
    private final BiosTemplateFirmwarePolicy policy;

    public List<ExecutionWarningResponse> of(List<AbstractProcessRequest> processList) {
        Optional<BasicUpdateRequest> firmware = first(processList, BasicUpdateRequest.class);
        Optional<BasicSettingRequest> biosSetting = first(processList, BasicSettingRequest.class);
        List<ExecutionWarningResponse> result = new ArrayList<>();
        firmware.filter(step -> !step.getBoardModel().isAuto())
                .ifPresent(step -> result.addAll(firmwareStepWarnings(step, biosSetting.isPresent())));
        biosSetting.ifPresent(step -> result.addAll(biosSettingWarnings(step, firmware)));
        return result;
    }

    /**
     * 보드를 지정한 펌웨어 업데이트. 자동 감지는 설계 때 메인보드를 알 수 없어 여기서 보지 않는다.
     * 화면은 경고 하나를 배지 하나로 그리므로 개시를 막는 사유와 생략되는 사유를 한 묶음씩으로 낸다.
     */
    private List<ExecutionWarningResponse> firmwareStepWarnings(BasicUpdateRequest firmware, boolean hasBiosSetting) {
        Long boardId = firmware.getBoardModel().boardModelId();
        List<String> blocking = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        if (biosTargetOf(firmware, boardId).isEmpty()) {
            boolean latest = firmware.getBios().isLatest();
            if (hasBiosSetting) {
                blocking.add(latest ? BIOS_NONE_BLOCKS_START : BIOS_SPECIFIED_UNUSABLE_BLOCKS_START);
            } else {
                skipped.add(latest ? BIOS_NONE_SKIPPED : BIOS_SPECIFIED_UNUSABLE_SKIPPED);
            }
        }
        if (firmware.getBmc().isLatest()
                && bmcRepository.findAllByBoardModel_IdAndIsDeletedFalse(boardId).stream().noneMatch(LifecycleEntity::isEnabled)) {
            skipped.add(BMC_NONE_SKIPPED);
        }
        List<ExecutionWarningResponse> result = new ArrayList<>();
        if (!blocking.isEmpty()) {
            result.add(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE, blocking, true));
        }
        if (!skipped.isEmpty()) {
            result.add(new ExecutionWarningResponse(SettingProcessType.BASIC_UPDATE, skipped, false));
        }
        return result;
    }

    private List<ExecutionWarningResponse> biosSettingWarnings(BasicSettingRequest biosSetting, Optional<BasicUpdateRequest> firmware) {
        if (firmware.isEmpty()) {
            return List.of(new ExecutionWarningResponse(SettingProcessType.BASIC_SETTING,
                    List.of(SettingSaveRequest.BIOS_SETTING_NEEDS_FIRMWARE_UPDATE), true));
        }
        List<String> reasons = new ArrayList<>();
        for (BiosSettingTemplate template : templateRepository.findAllById(biosSetting.getBiosSettingTemplateIds())) {
            templateReason(template, firmware.get()).ifPresent(reasons::add);
        }
        return reasons.isEmpty() ? List.of() : List.of(new ExecutionWarningResponse(SettingProcessType.BASIC_SETTING, reasons, true));
    }

    /** 그 템플릿의 메인보드에서 구울 BIOS 펌웨어와 템플릿을 대 본다. 보드를 지정한 정의서의 펌웨어 없음은 펌웨어 업데이트 쪽이 말한다. */
    private Optional<String> templateReason(BiosSettingTemplate template, BasicUpdateRequest firmware) {
        Long boardId = template.getBoardModel().getId();
        Optional<BoardBIOS> target = biosTargetOf(firmware, boardId);
        if (target.isPresent()) {
            return policy.applyBlockReason(template, target.get());
        }
        return firmware.getBoardModel().isAuto()
                ? Optional.of(BOARD_BIOS_NONE_PATTERN.replace("{0}", template.getBoardModel().getModelName()))
                : Optional.empty();
    }

    /** 그 메인보드에서 이 정의서가 구울 BIOS 펌웨어. 최신 버전이면 굽기 목표, 지정이면 그 펌웨어가 승인되고 활성일 때다. */
    private Optional<BoardBIOS> biosTargetOf(BasicUpdateRequest firmware, Long boardId) {
        if (firmware.getBios().isLatest()) {
            return BoardBiosCatalog.latestUsable(
                    biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(boardId));
        }
        return biosRepository.findByIdAndBoardModel_Id(firmware.getBios().firmwareId(), boardId).filter(BoardBIOS::isUsable);
    }

    private static <T> Optional<T> first(List<AbstractProcessRequest> processList, Class<T> type) {
        return processList.stream().filter(type::isInstance).map(type::cast).findFirst();
    }
}
