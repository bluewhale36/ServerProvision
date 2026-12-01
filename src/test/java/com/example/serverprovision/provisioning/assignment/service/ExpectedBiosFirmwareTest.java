package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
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

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 판정 펌웨어의 진리표. 굽기가 선택되면 그 목표 펌웨어, 아니면 진단이 본 현재 버전과 버전이 같은 승인된 펌웨어,
 * 둘 다 아니면 빈 값이다.
 */
class ExpectedBiosFirmwareTest {

    private final SettingDefinitionRepository definitionRepository = mock(SettingDefinitionRepository.class);
    private final FirmwareResolver firmwareResolver = mock(FirmwareResolver.class);
    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final ExpectedBiosFirmware expected = new ExpectedBiosFirmware(definitionRepository, firmwareResolver,
            biosRepository, JsonMapper.builder().build());

    private final BoardModel board = board(5L, "MS04-CE0");
    private final BoardBIOS f30 = approvedFirmware(3L, board, "F30");
    private final BoardBIOS f29 = approvedFirmware(2L, board, "F29");
    private final GuestServerDetail detail = mock(GuestServerDetail.class);

    @BeforeEach
    void setUp() {
        given(detail.getBoardModel()).willReturn(board);
        given(biosRepository.findById(3L)).willReturn(Optional.of(f30));
        given(biosRepository.findAllByBoardModel_IdAndVersionAndIsDeletedFalse(5L, "F29")).willReturn(List.of(f29));
    }

    private void definition(AbstractProcessRequest... steps) {
        List<SettingProcess> processes = Arrays.stream(steps).map(step -> {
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
    @DisplayName("굽기가 선택되면 판정 펌웨어는 굽기 목표 F30 이다. 서버의 현재 버전이 달라도 그렇다")
    void selected_usesFlashTarget() {
        definition(mock(BasicUpdateRequest.class));
        biosAxis(AxisResolution.selected(3L, "F30", "/img"));
        currentVersion("{\"biosVersion\":\"F29\"}");

        assertThat(expected.of(7L, detail)).containsSame(f30);
    }

    @Test
    @DisplayName("굽지 않으면(지정 펌웨어 미승인, 굽기 단계 없음) 현재 버전과 버전이 같은 승인된 펌웨어다")
    void notSelected_usesApprovedOfCurrentVersion() {
        definition(mock(BasicUpdateRequest.class));
        biosAxis(AxisResolution.of(FirmwareAxisReason.NOT_APPROVED));
        currentVersion("{\"biosVersion\":\" F29 \",\"bmcVersion\":\"13.06\"}");
        assertThat(expected.of(7L, detail)).containsSame(f29);

        definition();   // 굽기 단계가 없는 정의서
        assertThat(expected.of(7L, detail)).containsSame(f29);
    }

    @Test
    @DisplayName("현재 버전의 펌웨어가 등록만 되고 승인되지 않았으면 빈 값이다(그 자료로는 판정하지 않는다)")
    void currentVersionUnapproved_isEmpty() {
        definition();
        currentVersion("{\"biosVersion\":\"F28\"}");
        given(biosRepository.findAllByBoardModel_IdAndVersionAndIsDeletedFalse(5L, "F28"))
                .willReturn(List.of(firmware(1L, board, "F28")));

        assertThat(expected.of(7L, detail)).isEmpty();
    }

    @Test
    @DisplayName("현재 버전을 모르면 빈 값이다: 진단 전, 보고에 없음, 형식이 어긋남, 등록되지 않은 버전")
    void currentUnknown_isEmpty() {
        definition();
        currentVersion(null);
        assertThat(expected.of(7L, detail)).isEmpty();

        currentVersion("{\"bmcVersion\":\"13.06\"}");
        assertThat(expected.of(7L, detail)).isEmpty();

        currentVersion("not json");
        assertThat(expected.of(7L, detail)).isEmpty();

        currentVersion("{\"biosVersion\":\"F99\"}");
        assertThat(expected.of(7L, detail)).isEmpty();
    }

    @Test
    @DisplayName("서버 상세가 없거나 보드가 정해지지 않았으면 빈 값이다")
    void noDetail() {
        assertThat(expected.of(7L, null)).isEmpty();
        given(detail.getBoardModel()).willReturn(null);
        assertThat(expected.of(7L, detail)).isEmpty();
    }
}
