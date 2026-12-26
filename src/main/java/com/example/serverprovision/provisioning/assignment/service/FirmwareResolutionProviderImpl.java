package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolutionProvider;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * 펌웨어 해석 공급자 구현(E2-1-b) — 엔진이 선언한 확장점을 할당 도메인이 채운다. 방향이 이렇게
 * 뒤집혀 있는 이유는 {@code execution → provisioning} 참조를 만들지 않기 위해서이며,
 * {@code OwnedPhasesProviderImpl} 이 같은 이유로 먼저 쓴 방식이다.
 *
 * <p>입력 둘을 잇는 것이 이 클래스의 일이다 — ① 활성 할당 스냅샷에 동결된 펌웨어 갱신 단계 payload
 * ② 게스트가 실제로 꽂고 있는 보드(등록 시점에 확정된 하드 FK). 판정 자체는 {@link FirmwareResolver}
 * 가 하고, 여기서는 재료를 모아 넘기고 "해당 없음"(할당 없음 · 그 단계 없음)을 empty 로 구분한다.</p>
 */
@Component
@RequiredArgsConstructor
public class FirmwareResolutionProviderImpl implements FirmwareResolutionProvider {

    private final SettingAssignmentSnapshotRepository assignmentRepository;
    private final GuestServerDetailRepository guestServerDetailRepository;
    private final FirmwareResolver firmwareResolver;
    private final BiosSettingApplicability biosSettingApplicability;
    private final ProvisioningHistoryRepository historyRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<FirmwareResolution> resolveFor(UUID guestServerId) {
        Optional<SettingAssignmentSnapshot> assignment = assignmentRepository
                .findByGuestServer_IdAndSupersededAtIsNull(guestServerId);
        Optional<BasicUpdateRequest> firmware = assignment
                .flatMap(snapshot -> snapshot.processRequestOf(BasicUpdateRequest.class));
        if (firmware.isEmpty()) {
            return Optional.empty();   // 할당이 없거나 정의서에 펌웨어 갱신 단계가 없다 — 판정 대상 아님
        }
        // 보드 모델은 상세 1:1 행이 든다. 상세가 없는 것은 등록 트랜잭션의 1:1 불변 위반이라
        // 판정을 지어내지 않고 "해당 없음" 으로 물러선다(그 데이터 손상은 다른 경로가 드러낸다).
        return guestServerDetailRepository.findByServerIdWithBoardModel(guestServerId)
                .map(detail -> detail.getBoardModel().getId())
                .map(boardModelId -> withBiosSetting(assignment.get(), boardModelId,
                        firmwareResolver.resolve(firmware.get(), boardModelId)))
                // 앞 시도에서 처리된 펌웨어는 다시 굽지 않는다. 등급이 그 자원의 지금 상태를 따지지 않게 함께 싣는다(HF70).
                .map(resolution -> resolution.withSettled(FlashLedger.settledAxesOf(
                        historyRepository.findAllByServerIdOrderByStartedAt(guestServerId))));
    }

    /**
     * BIOS 설정이 뒤따르는 할당이면 BIOS 굽기를 건너뛸 수 없다. 구울 수 없거나 템플릿이 그 펌웨어와 맞지 않으면
     * BIOS 쪽 결과를 차단으로 바꾼다. 진입 게이트, 굽기 워커, 화면의 계획이 모두 이 결과를 읽으므로 같은 답을 본다.
     */
    private FirmwareResolution withBiosSetting(SettingAssignmentSnapshot assignment, Long boardModelId,
                                               FirmwareResolution resolved) {
        return biosSettingApplicability.flashBlockReason(assignment, boardModelId, resolved.bios())
                .map(sentence -> new FirmwareResolution(
                        AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED, sentence), resolved.bmc()))
                .orElse(resolved);
    }
}
