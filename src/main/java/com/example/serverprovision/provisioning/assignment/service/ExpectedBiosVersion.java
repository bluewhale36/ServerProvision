package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.vo.SoftwareSpec;
import com.example.serverprovision.provisioning.biossetting.service.BiosRegistryResolver;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersionTarget;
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
 * 그 할당이 끝났을 때 서버가 돌릴 BIOS 버전(S23-2-1 D12). 정의서의 BIOS 굽기 축이 선택되면 그 목표 버전, 아니면 진단이 본
 * 서버의 현재 버전, 그것도 모르면 보드의 1위 번들로 대신한다. 굽기 판정은 다시 만들지 않고 {@link FirmwareResolver} 를 부른다.
 * 할당 판정 · 서버 상세의 할당 폼 · 그룹 일괄 할당 미리보기가 이 하나를 쓴다.
 */
@Component
@RequiredArgsConstructor
public class ExpectedBiosVersion {

    private final SettingDefinitionRepository definitionRepository;
    private final FirmwareResolver firmwareResolver;
    private final BiosRegistryResolver registryResolver;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public BiosVersionTarget of(Long definitionId, GuestServerDetail detail) {
        if (detail == null || detail.getBoardModel() == null) {
            return BiosVersionTarget.unknown(null);
        }
        Optional<BiosVersion> flashed = definitionRepository.findById(definitionId)
                .flatMap(ExpectedBiosVersion::firmwareStepOf)
                .map(step -> firmwareResolver.resolve(step, detail.getBoardModel().getId()).bios())
                .filter(AxisResolution::isSelected)
                .map(bios -> BiosVersion.of(bios.display()));
        return flashed.or(() -> currentVersionOf(detail))
                .map(BiosVersionTarget::expected)
                .orElseGet(() -> BiosVersionTarget.unknown(
                        registryResolver.topBundleVersion(detail.getBoardModel()).orElse(null)));
    }

    private static Optional<BasicUpdateRequest> firmwareStepOf(SettingDefinition definition) {
        return definition.getProcesses().stream()
                .map(SettingProcess::getPayload)
                .map(payload -> payload.request())
                .filter(BasicUpdateRequest.class::isInstance)
                .map(BasicUpdateRequest.class::cast)
                .findFirst();
    }

    /** 진단이 적재한 현재 BIOS 버전. 진단 전이거나 보고에 없으면 empty. */
    private Optional<BiosVersion> currentVersionOf(GuestServerDetail detail) {
        String json = detail.getSoftwareSpec();
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            String version = objectMapper.readValue(json, SoftwareSpec.class).biosVersion();
            return version == null || version.isBlank() ? Optional.empty() : Optional.of(BiosVersion.of(version));
        } catch (RuntimeException e) {
            return Optional.empty();   // 보고 형식이 어긋났다 — 판정 버전 미상으로 물러선다(조회 화면과 같은 관용)
        }
    }
}
