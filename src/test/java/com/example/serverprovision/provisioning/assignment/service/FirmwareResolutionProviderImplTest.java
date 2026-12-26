package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.FirmwareSelectionRequest;
import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 굽기 해석 공급자가 할당과 서버의 메인보드를 이어 해석을 돌리고, BIOS 설정 판정에 사유가 있으면 BIOS 쪽 결과만 차단으로 바꾸는 것을
 * 고정한다. 진입 게이트, 굽기 워커, 서버 상세의 계획이 모두 이 결과를 읽는다.
 */
class FirmwareResolutionProviderImplTest {

    private static final UUID GUEST = UUID.randomUUID();
    private static final long BOARD = 5L;
    private static final String SENTENCE =
            "BIOS 세팅 템플릿(표준 BIOS)이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";

    private final SettingAssignmentSnapshotRepository assignments = mock(SettingAssignmentSnapshotRepository.class);
    private final GuestServerDetailRepository details = mock(GuestServerDetailRepository.class);
    private final FirmwareResolver firmwareResolver = mock(FirmwareResolver.class);
    private final BiosSettingApplicability applicability = mock(BiosSettingApplicability.class);
    private final ProvisioningHistoryRepository histories = mock(ProvisioningHistoryRepository.class);
    private final FirmwareResolutionProviderImpl provider =
            new FirmwareResolutionProviderImpl(assignments, details, firmwareResolver, applicability, histories);

    private final FirmwareResolution resolved = new FirmwareResolution(
            AxisResolution.selected(9L, "F47", "/firmware/bios/image.RBU"),
            AxisResolution.selected(2L, "13.06.27", "/firmware/bmc/image.ima_enc"));

    private static BasicUpdateRequest firmwareStep() {
        FirmwareSelectionRequest latest = new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null);
        return new BasicUpdateRequest(new BoardModelSelectionRequest(BoardModelSelectionMode.AUTO, null), latest, latest);
    }

    /** 활성 할당과 서버의 메인보드를 놓는다. 굽기 해석은 BIOS F47, BMC 13.06.27 을 고른다. */
    private SettingAssignmentSnapshot assignedWithFirmwareStep() {
        SettingAssignmentSnapshot snapshot = mock(SettingAssignmentSnapshot.class);
        given(snapshot.processRequestOf(BasicUpdateRequest.class)).willReturn(Optional.of(firmwareStep()));
        given(assignments.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.of(snapshot));
        BoardModel board = mock(BoardModel.class);
        given(board.getId()).willReturn(BOARD);
        GuestServerDetail detail = mock(GuestServerDetail.class);
        given(detail.getBoardModel()).willReturn(board);
        given(details.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.of(detail));
        given(firmwareResolver.resolve(any(), any())).willReturn(resolved);
        return snapshot;
    }

    @Test
    @DisplayName("할당이 없거나 할당에 펌웨어 업데이트 단계가 없으면 해석 대상이 아니다")
    void noAssignmentOrNoFirmwareStep_isEmpty() {
        given(assignments.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.empty());
        assertThat(provider.resolveFor(GUEST)).isEmpty();

        SettingAssignmentSnapshot settingOnly = mock(SettingAssignmentSnapshot.class);
        given(settingOnly.processRequestOf(BasicUpdateRequest.class)).willReturn(Optional.empty());
        given(assignments.findByGuestServer_IdAndSupersededAtIsNull(GUEST)).willReturn(Optional.of(settingOnly));
        assertThat(provider.resolveFor(GUEST)).isEmpty();

        verify(firmwareResolver, never()).resolve(any(), any());
        verify(applicability, never()).flashBlockReason(any(), any(), any());
    }

    @Test
    @DisplayName("서버의 메인보드를 알 수 없으면 판정을 지어내지 않고 해석 대상이 아니라고 답한다")
    void noDetail_isEmpty() {
        assignedWithFirmwareStep();
        given(details.findByServerIdWithBoardModel(GUEST)).willReturn(Optional.empty());

        assertThat(provider.resolveFor(GUEST)).isEmpty();
    }

    @Test
    @DisplayName("BIOS 설정 판정에 사유가 없으면 해석 결과를 그대로 낸다")
    void noBlock_keepsResolution() {
        SettingAssignmentSnapshot snapshot = assignedWithFirmwareStep();
        given(applicability.flashBlockReason(snapshot, BOARD, resolved.bios())).willReturn(Optional.empty());

        assertThat(provider.resolveFor(GUEST)).contains(resolved);
    }

    @Test
    @DisplayName("BIOS 설정 판정에 사유가 있으면 BIOS 쪽 결과만 차단과 그 문장으로 바꾸고 BMC 쪽은 그대로 둔다")
    void block_replacesBiosAxisOnly() {
        SettingAssignmentSnapshot snapshot = assignedWithFirmwareStep();
        given(applicability.flashBlockReason(snapshot, BOARD, resolved.bios())).willReturn(Optional.of(SENTENCE));

        FirmwareResolution result = provider.resolveFor(GUEST).orElseThrow();

        assertThat(result.bios().reason()).isEqualTo(FirmwareAxisReason.BIOS_SETTING_BLOCKED);
        assertThat(result.bios().isBlocked()).isTrue();
        assertThat(result.bios().message("BIOS")).isEqualTo("BIOS: " + SENTENCE);
        assertThat(result.bmc()).isSameAs(resolved.bmc());
        assertThat(result.grade()).isEqualTo(ReadinessGrade.BLOCKED);
        assertThat(result.wireSummary()).isEqualTo("BIOS=BIOS_SETTING_BLOCKED BMC=13.06.27");
    }

    @Test
    @DisplayName("판정에는 방금 해석한 BIOS 쪽 결과와 서버의 메인보드를 넘긴다")
    void passesResolvedBiosAxisToJudgement() {
        SettingAssignmentSnapshot snapshot = assignedWithFirmwareStep();
        given(applicability.flashBlockReason(any(), any(), any())).willReturn(Optional.empty());

        provider.resolveFor(GUEST);

        verify(applicability).flashBlockReason(snapshot, BOARD, resolved.bios());
    }

    @Test
    @DisplayName("HF70: 앞 시도에서 BIOS 를 구운 서버는 BIOS 쪽이 차단이어도 남은 BMC 만으로 준비됨이다")
    void flashedBios_isLeftOutOfTheGrade() {
        SettingAssignmentSnapshot snapshot = assignedWithFirmwareStep();
        given(applicability.flashBlockReason(snapshot, BOARD, resolved.bios())).willReturn(Optional.of(SENTENCE));
        ProvisioningHistory flashed = ProvisioningHistory.instant(GuestServer.builder().id(GUEST).build(),
                FirmwareAxis.BIOS.getStep(), ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.FLASH_COMPLETED, "전송 완료"), LocalDateTime.now());
        given(histories.findAllByServerIdOrderByStartedAt(GUEST)).willReturn(List.of(flashed));

        FirmwareResolution result = provider.resolveFor(GUEST).orElseThrow();

        assertThat(result.settled()).containsExactly(FirmwareAxis.BIOS);
        assertThat(result.grade()).isEqualTo(ReadinessGrade.READY);
    }
}
