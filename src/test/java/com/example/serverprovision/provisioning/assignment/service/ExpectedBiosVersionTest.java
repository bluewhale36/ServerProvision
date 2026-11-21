package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTargetBasis;
import com.example.serverprovision.provisioning.biossetting.service.BiosRegistryResolver;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersionTarget;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.repository.SettingDefinitionRepository;
import com.example.serverprovision.provisioning.setting.vo.ProcessPayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * S23-2-1 D12 진리표 — 판정 버전 = 굽기 축이 SELECTED 면 그 목표, 아니면 진단이 본 현재 버전, 그것도 모르면 1위 번들(미상).
 */
class ExpectedBiosVersionTest {

    private final SettingDefinitionRepository definitionRepository = mock(SettingDefinitionRepository.class);
    private final FirmwareResolver firmwareResolver = mock(FirmwareResolver.class);
    private final BiosRegistryResolver registryResolver = mock(BiosRegistryResolver.class);
    private final ExpectedBiosVersion expected = new ExpectedBiosVersion(definitionRepository, firmwareResolver,
            registryResolver, JsonMapper.builder().build());

    private final BoardModel board = mock(BoardModel.class);
    private final GuestServerDetail detail = mock(GuestServerDetail.class);

    @BeforeEach
    void setUp() {
        given(board.getId()).willReturn(5L);
        given(detail.getBoardModel()).willReturn(board);
        given(registryResolver.topBundleVersion(board)).willReturn(Optional.of(BiosVersion.of("F31")));
    }

    private void definition(AbstractProcessRequest... steps) {
        List<SettingProcess> processes = java.util.Arrays.stream(steps).map(step -> {
            SettingProcess process = mock(SettingProcess.class);
            given(process.getPayload()).willReturn(new ProcessPayload(step));
            return process;
        }).toList();
        SettingDefinition definition = mock(SettingDefinition.class);
        given(definition.getProcesses()).willReturn(processes);
        given(definitionRepository.findById(7L)).willReturn(Optional.of(definition));
    }

    private void biosAxis(AxisResolution bios) {
        given(firmwareResolver.resolve(any(BasicUpdateRequest.class), eq(5L)))
                .willReturn(new FirmwareResolution(bios, AxisResolution.of(FirmwareAxisReason.NO_CANDIDATE)));
    }

    private void currentVersion(String json) {
        given(detail.getSoftwareSpec()).willReturn(json);
    }

    @Test
    @DisplayName("굽기 축 SELECTED(지정 F30 · 1위가 F31 이어도) — 판정 버전은 굽기 목표 F30")
    void selected_usesFlashTarget() {
        definition(mock(BasicUpdateRequest.class));
        biosAxis(AxisResolution.selected(3L, "F30", "/img"));
        currentVersion("{\"biosVersion\":\"F29\"}");

        BiosVersionTarget target = expected.of(7L, detail);

        assertThat(target.version()).isEqualTo(BiosVersion.of("F30"));
        assertThat(target.basis()).isEqualTo(BiosTargetBasis.EXPECTED);
    }

    @Test
    @DisplayName("지정 번들이 비활성(DISABLED) · 굽기 단계 없음 — 굽지 않으니 서버의 현재 버전")
    void notSelected_usesCurrentVersion() {
        definition(mock(BasicUpdateRequest.class));
        biosAxis(AxisResolution.of(FirmwareAxisReason.DISABLED));
        currentVersion("{\"biosVersion\":\"F29\",\"bmcVersion\":\"13.06\"}");
        assertThat(expected.of(7L, detail)).isEqualTo(BiosVersionTarget.expected(BiosVersion.of("F29")));

        definition();   // 굽기 단계 없는 정의서
        assertThat(expected.of(7L, detail)).isEqualTo(BiosVersionTarget.expected(BiosVersion.of("F29")));
    }

    @Test
    @DisplayName("현재 버전 미상(진단 전 · 보고에 없음 · 형식 어긋남) — 1위 번들로 대신하는 미상")
    void currentUnknown_fallsBackToTopBundle() {
        definition();
        currentVersion(null);
        assertThat(expected.of(7L, detail)).isEqualTo(BiosVersionTarget.unknown(BiosVersion.of("F31")));

        currentVersion("{\"bmcVersion\":\"13.06\"}");
        assertThat(expected.of(7L, detail).basis()).isEqualTo(BiosTargetBasis.UNKNOWN);

        currentVersion("not json");
        assertThat(expected.of(7L, detail).basis()).isEqualTo(BiosTargetBasis.UNKNOWN);
    }

    @Test
    @DisplayName("서버 상세가 없으면(보드 미확정) 버전 없는 미상")
    void noDetail() {
        assertThat(expected.of(7L, null)).isEqualTo(BiosVersionTarget.unknown(null));
    }
}
