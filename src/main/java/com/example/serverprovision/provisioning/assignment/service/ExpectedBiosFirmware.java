package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.vo.SoftwareSpec;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;

/**
 * 그 할당이 끝났을 때 서버가 돌릴 BIOS 펌웨어. 정의서의 BIOS 굽기가 선택되면 그 목표 펌웨어, 아니면 진단이 본 현재 버전과
 * 버전이 같은 승인된 펌웨어다. 둘 다 아니면 빈 값이고, 호출자는 그 보드의 굽기 목표 펌웨어로 대신한다.
 * 굽기 판정은 다시 만들지 않고 {@link FirmwareResolver} 를 부른다.
 */
@Component
@RequiredArgsConstructor
public class ExpectedBiosFirmware {

    private final SettingDefinitionRepository definitionRepository;
    private final FirmwareResolver firmwareResolver;
    private final BiosRepository biosRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Optional<BoardBIOS> of(Long definitionId, GuestServerDetail detail) {
        if (detail == null || detail.getBoardModel() == null) {
            return Optional.empty();
        }
        Long boardId = detail.getBoardModel().getId();
        Optional<BoardBIOS> flashed = definitionRepository.findById(definitionId)
                .flatMap(ExpectedBiosFirmware::firmwareStepOf)
                .map(step -> firmwareResolver.resolve(step, boardId).bios())
                .filter(AxisResolution::isSelected)
                .flatMap(bios -> biosRepository.findById(bios.firmwareId()));
        return flashed.or(() -> currentVersionOf(detail).flatMap(version -> approvedOf(boardId, version)));
    }

    private static Optional<BasicUpdateRequest> firmwareStepOf(SettingDefinition definition) {
        return definition.getProcesses().stream()
                .map(SettingProcess::getPayload)
                .map(payload -> payload.request())
                .filter(BasicUpdateRequest.class::isInstance)
                .map(BasicUpdateRequest.class::cast)
                .findFirst();
    }

    /** 그 보드에서 버전이 같은 승인된 펌웨어. 굽지 않는 정의서의 판정에만 쓴다. */
    private Optional<BoardBIOS> approvedOf(Long boardId, String version) {
        return biosRepository.findAllByBoardModel_IdAndVersionAndIsDeletedFalse(boardId, version).stream()
                .filter(BoardBIOS::isApproved)
                .findFirst();
    }

    /** 진단이 적재한 현재 BIOS 버전. 진단 전이거나 보고에 없으면 빈 값이다. */
    private Optional<String> currentVersionOf(GuestServerDetail detail) {
        String json = detail.getSoftwareSpec();
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            String version = objectMapper.readValue(json, SoftwareSpec.class).biosVersion();
            return version == null || version.isBlank() ? Optional.empty() : Optional.of(version.trim());
        } catch (RuntimeException e) {
            return Optional.empty();   // 보고 형식이 어긋났다. 판정 펌웨어를 모르는 것으로 물러선다
        }
    }
}
