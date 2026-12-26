package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E2-1-b CP5 결함 F-1 정정 — 재시도 차단은 "실패 지점" 만으로 정할 수 없다. 굽다가 난 실패는 원인
 * 확인 전 재시도가 위험하지만(DEC-4), 자원 결손 시한 만료는 <b>한 번도 굽지 않은 실패</b>라 자원을
 * 되살린 뒤 다시 시도할 수 있어야 한다. 그 구분이 없으면 이 슬라이스의 회복 경로가 끊긴다.
 */
@ExtendWith(MockitoExtension.class)
class RetryPolicyTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 8, 22, 12, 0);

    @Mock ProvisioningHistoryRepository provisioningHistoryRepository;
    @InjectMocks RetryPolicy retryPolicy;

    private final GuestServer server = GuestServer.builder()
            .id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();

    private ProvisioningProgress failedAt(ProvisioningPhaseStep step) {
        ProvisioningProgress p = ProvisioningProgress.builder()
                .id(UUID.randomUUID()).guestServer(server)
                .currentStep(step).lastTransitionAt(T).build();
        p.start(T);
        p.markFailed(T);
        return p;
    }

    private ProvisioningHistory failureRow(ProvisioningPhaseStep step, String meta) {
        return ProvisioningHistory.instant(server, step, ProvisioningStatus.FAILED, meta, T);
    }

    @Test
    @DisplayName("굽다가 난 펌웨어 실패 → 차단 (원인 미상 재시도는 장비를 못 쓰게 만들 수 있다)")
    void firmwareFlashFailure_isBlocked() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        List<ProvisioningHistory> history = List.of(
                failureRow(ProvisioningPhaseStep.BIOS_UPDATING, "{\"reason\":\"flash timeout\"}"));

        assertThat(retryPolicy.isBlocked(progress, history)).isTrue();
        assertThat(retryPolicy.isRetryable(progress, history)).isFalse();
    }

    @Test
    @DisplayName("착수한 뒤 건너뛸 수 없는 펌웨어를 구울 수 없게 된 실패 → 차단 (전원을 끈 뒤라 재시도하면 진입 판정 없이 워커만 돈다)")
    void resolveBlockedAfterStart_isBlocked() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        List<ProvisioningHistory> history = List.of(
                failureRow(ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningHistory.flashOutcomeMeta(FlashLedger.RESOLVE_BLOCKED,
                        "BIOS: BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 펌웨어 파일을 찾을 수 없습니다.")));

        assertThat(retryPolicy.isBlocked(progress, history)).isTrue();
        assertThat(retryPolicy.isRetryable(progress, history)).isFalse();
        assertThat(retryPolicy.blockOf(progress, history))
                .contains(com.example.serverprovision.execution.enums.RetryBlock.FIRMWARE_NOT_FLASHED);
    }

    @Test
    @DisplayName("자원 결손 시한 만료 → 차단하지 않는다 : 굽지 않은 실패라 자원을 되살리면 재개할 수 있다(F-1)")
    void shortageTimeout_isRetryable() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        List<ProvisioningHistory> history = List.of(
                failureRow(ProvisioningPhaseStep.BIOS_UPDATING,
                        ProvisioningHistory.holdTtlMeta("BIOS=SIGNATURE_INVALID", Duration.ofHours(48))));

        assertThat(retryPolicy.isBlocked(progress, history)).isFalse();
        assertThat(retryPolicy.isRetryable(progress, history)).isTrue();
    }

    @Test
    @DisplayName("같은 시각의 실패 행만 본다 — 예전에 시한 만료로 실패했던 이력이 이번 차단을 풀지 않는다")
    void onlyTheFailureOfThisMoment_counts() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        List<ProvisioningHistory> history = List.of(
                ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningStatus.FAILED,
                        ProvisioningHistory.holdTtlMeta("BIOS=FILE_MISSING", Duration.ofHours(48)), T.minusDays(3)),
                failureRow(ProvisioningPhaseStep.BIOS_UPDATING, "{\"reason\":\"flash timeout\"}"));

        assertThat(retryPolicy.isBlocked(progress, history)).isTrue();
    }

    @Test
    @DisplayName("비펌웨어 실패 · 미실패는 애초에 차단 후보가 아니다 — 원장을 묻지도 않는다")
    void nonFirmwareOrNotFailed_isNeverBlocked() {
        ProvisioningProgress diagnostic = failedAt(ProvisioningPhaseStep.INFORMATION_COLLECTING);
        assertThat(retryPolicy.isBlocked(diagnostic)).isFalse();

        ProvisioningProgress running = ProvisioningProgress.builder()
                .id(UUID.randomUUID()).guestServer(server)
                .currentStep(ProvisioningPhaseStep.BIOS_UPDATING).lastTransitionAt(T).build();
        running.start(T);
        assertThat(retryPolicy.isBlocked(running)).isFalse();

        org.mockito.Mockito.verifyNoInteractions(provisioningHistoryRepository);
    }

    @Test
    @DisplayName("복귀 시한 만료 → 차단하지 않는다 : 모든 축을 다 구운 뒤의 실패라 재시도가 굽기를 다시 열지 않는다(2026-08-27 실기)")
    void returnTimeout_isRetryable() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BMC_UPDATING);
        List<ProvisioningHistory> history = List.of(
                ProvisioningHistory.instant(server, ProvisioningPhaseStep.BMC_UPDATING, ProvisioningStatus.SUCCEEDED,
                        ProvisioningHistory.flashTargetMeta("13.06.27", 3L, "/redfish/v1/TaskService/TaskMonitors/3"), T.minusMinutes(20)),
                failureRow(ProvisioningPhaseStep.BMC_UPDATING,
                        ProvisioningHistory.flashOutcomeMeta(FlashLedger.RETURN_TIMEOUT, "전원을 넣은 뒤 시한 안에 돌아오지 않았습니다")));

        assertThat(retryPolicy.isBlocked(progress, history)).isFalse();
        assertThat(retryPolicy.isRetryable(progress, history)).isTrue();
    }

    @Test
    @DisplayName("E4-1-b-7 OS 설정 실패 → 언제나 차단(설치 중 적용이라 다시 해도 결과가 같다), 원장을 읽지 않는다")
    void osSettingFailure_isBlocked() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.OS_SETTING);

        assertThat(retryPolicy.blockOf(progress)).contains(com.example.serverprovision.execution.enums.RetryBlock.OS_SETTING_APPLIED);
        assertThat(retryPolicy.isRetryable(progress, java.util.List.of())).isFalse();
        org.mockito.Mockito.verifyNoInteractions(provisioningHistoryRepository);
    }

    @Test
    @DisplayName("E4-1-b-7 OS 설치 실패 → 차단하지 않는다(사유 없음)")
    void osInstallFailure_isRetryable() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.OS_INSTALLING);

        assertThat(retryPolicy.blockOf(progress, java.util.List.of())).isEmpty();
    }

    @Test
    @DisplayName("HF56 정의서 탓 설치 실패(원인 MISSING_PACKAGE) → 차단, 원인을 모르는 설치 실패(UNKNOWN · 기록 없음) → 열림")
    void osInstallDefinitionFailure_isBlocked() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.OS_INSTALLING);
        assertThat(retryPolicy.blockOf(progress, List.of(failureRow(ProvisioningPhaseStep.OS_INSTALLING,
                "{\"reason\":\"INSTALLER_ERROR\",\"installerCause\":\"MISSING_PACKAGE\"}"))))
                .contains(com.example.serverprovision.execution.enums.RetryBlock.OS_INSTALL_DEFINITION);
        assertThat(retryPolicy.blockOf(progress, List.of(failureRow(ProvisioningPhaseStep.OS_INSTALLING,
                "{\"reason\":\"INSTALLER_ERROR\",\"installerCause\":\"UNKNOWN\"}")))).isEmpty();
        assertThat(retryPolicy.blockOf(progress, List.of(failureRow(ProvisioningPhaseStep.OS_INSTALLING,
                "{\"reason\":\"INSTALL_TIMEOUT\"}")))).isEmpty();
        // 일시적 실패일 수 있는 원인(프레임 + 이름)은 막지 않는다(HF56 독립 검토)
        assertThat(retryPolicy.blockOf(progress, List.of(failureRow(ProvisioningPhaseStep.OS_INSTALLING,
                "{\"reason\":\"INSTALLER_ERROR\",\"installerCause\":\"PACKAGE_INSTALL_FAILED\"}")))).isEmpty();
    }

    @Test
    @DisplayName("HF62 정의서 항목 미완(SETTINGS_INCOMPLETE) → 차단, 설치 원본 미완(INSTALL_SOURCE_INCOMPLETE) → 열림")
    void incompleteSpokes_blockOnlyDefinitionItems() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.OS_INSTALLING);
        assertThat(retryPolicy.blockOf(progress, List.of(failureRow(ProvisioningPhaseStep.OS_INSTALLING,
                "{\"reason\":\"INSTALLER_ERROR\",\"installerCause\":\"SETTINGS_INCOMPLETE\"}"))))
                .contains(com.example.serverprovision.execution.enums.RetryBlock.OS_INSTALL_DEFINITION);
        assertThat(retryPolicy.blockOf(progress, List.of(failureRow(ProvisioningPhaseStep.OS_INSTALLING,
                "{\"reason\":\"INSTALLER_ERROR\",\"installerCause\":\"INSTALL_SOURCE_INCOMPLETE\"}")))).isEmpty();
    }

    @Test
    @DisplayName("HF56 예전 회차의 정의서 탓 실패 행(실패 시각이 다름)은 이번 설치 실패를 막지 않는다")
    void osInstallDefinitionFailure_olderRoundIgnored() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.OS_INSTALLING);
        ProvisioningHistory older = ProvisioningHistory.instant(server, ProvisioningPhaseStep.OS_INSTALLING, ProvisioningStatus.FAILED,
                "{\"reason\":\"INSTALLER_ERROR\",\"installerCause\":\"MISSING_PACKAGE\"}", T.minusHours(1));
        assertThat(retryPolicy.blockOf(progress, List.of(older))).isEmpty();
    }

    @Test
    @DisplayName("HF56 가드 경로(원장을 스스로 읽는 blockOf): OS 설치 실패면 원장을 읽어 정의서 탓을 막는다")
    void osInstallDefinitionFailure_guardPathReadsLedger() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.OS_INSTALLING);
        org.mockito.BDDMockito.given(provisioningHistoryRepository.findAllByServerIdOrderByStartedAt(server.getId()))
                .willReturn(List.of(failureRow(ProvisioningPhaseStep.OS_INSTALLING,
                        "{\"reason\":\"INSTALLER_ERROR\",\"installerCause\":\"MISSING_PACKAGE\"}")));
        assertThat(retryPolicy.blockOf(progress)).contains(com.example.serverprovision.execution.enums.RetryBlock.OS_INSTALL_DEFINITION);
        assertThat(retryPolicy.isBlocked(progress)).isTrue();
    }

    // ==== HF44 — 실패의 종류로 가른다 ============================================

    private ProvisioningHistory closedFlashRecord(ProvisioningPhaseStep step, String reason, String taskPath) {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server, step, T.minusMinutes(5),
                ProvisioningHistory.flashTargetMeta("BIOS F47", "F47", 9L, taskPath));
        row.closeFlash(ProvisioningStatus.FAILED, reason, "사유", T);
        return row;
    }

    @Test
    @DisplayName("HF44 굽기 전의 BMC 미도달 → 차단하지 않는다 : 아무것도 굽지 않았고 재시도하면 착수부터 다시 한다")
    void bmcUnreachableBeforeFlash_isRetryable() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        List<ProvisioningHistory> history = List.of(failureRow(ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.BMC_UNREACHABLE, "BMC 에 닿지 못했고 새 주소도 찾지 못했습니다")));

        assertThat(retryPolicy.blockOf(progress, history)).isEmpty();
        assertThat(retryPolicy.isRetryable(progress, history)).isTrue();
    }

    @Test
    @DisplayName("HF44 BMC 신원 불일치 → 차단하지 않는다 : 신원 확인은 굽는 중에 부르지 않는다")
    void identityMismatch_isRetryable() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BMC_UPDATING);
        List<ProvisioningHistory> history = List.of(failureRow(ProvisioningPhaseStep.BMC_UPDATING,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.IDENTITY_MISMATCH, "응답한 장비의 보드 시리얼이 이 서버와 다릅니다")));

        assertThat(retryPolicy.isRetryable(progress, history)).isTrue();
    }

    @Test
    @DisplayName("HF44 굽는 중의 BMC 미응답 → 차단 : 사유 코드는 같아도 굽기 기록을 닫은 실패다. 풀면 엔진이 그 펌웨어를 다시 굽는다")
    void bmcUnreachableWhileFlashing_isBlocked() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        List<ProvisioningHistory> history = List.of(closedFlashRecord(ProvisioningPhaseStep.BIOS_UPDATING,
                FlashLedger.BMC_UNREACHABLE, "/redfish/v1/TaskService/Tasks/1"));

        assertThat(retryPolicy.blockOf(progress, history)).contains(com.example.serverprovision.execution.enums.RetryBlock.FIRMWARE_FLASH);
    }

    @Test
    @DisplayName("HF44 BMC 가 굽기 요청을 거절함 → 차단, 사유는 '굽지 못함' : 굽다가 난 실패와 문장이 다르다")
    void rejectedFlashRequest_isBlockedAsNotFlashed() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        List<ProvisioningHistory> history = List.of(closedFlashRecord(ProvisioningPhaseStep.BIOS_UPDATING,
                FlashLedger.FLASH_EXCEPTION, null));

        assertThat(retryPolicy.blockOf(progress, history))
                .contains(com.example.serverprovision.execution.enums.RetryBlock.FIRMWARE_NOT_FLASHED);
        assertThat(retryPolicy.isRetryable(progress, history)).isFalse();
    }

    @Test
    @DisplayName("HF44 같은 시각의 실패 행이 둘이면 엄한 쪽을 따른다 : 이어 갈 수 있는 행이 있어도 굽는 중의 실패가 있으면 차단")
    void severestKindWins() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        List<ProvisioningHistory> history = List.of(
                failureRow(ProvisioningPhaseStep.BIOS_UPDATING,
                        ProvisioningHistory.flashOutcomeMeta(FlashLedger.RETURN_TIMEOUT, "전원을 넣은 뒤 시한 안에 돌아오지 않았습니다")),
                closedFlashRecord(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.FLASH_TIMEOUT, "/redfish/v1/TaskService/Tasks/1"));

        assertThat(retryPolicy.blockOf(progress, history)).contains(com.example.serverprovision.execution.enums.RetryBlock.FIRMWARE_FLASH);
    }

    @Test
    @DisplayName("HF44 실패 시각의 실패 행을 찾지 못하면 차단 : 재시도를 여는 판정이라 모르면 막는다")
    void noFailureRow_isBlocked() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);

        assertThat(retryPolicy.blockOf(progress, List.of())).contains(com.example.serverprovision.execution.enums.RetryBlock.FIRMWARE_FLASH);
    }

    @Test
    @DisplayName("HF48-1 착수 전 대기에서 운영자가 그만둔 실패 → 차단하지 않는다 : 굽기 명령을 보낸 적이 없다")
    void operatorStopBeforeStart_isRetryable() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        List<ProvisioningHistory> history = List.of(
                failureRow(ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningHistory.OPERATOR_ORIGIN_META));

        assertThat(retryPolicy.isBlocked(progress, history)).isFalse();
        assertThat(retryPolicy.isRetryable(progress, history)).isTrue();
    }

    @Test
    @DisplayName("HF48-1 굽기 기록이 열린 채 남아 있으면 실패 행이 운영자의 것이어도 차단한다 : 굽는 중일 수 있다")
    void openFlashRecord_blocksWhateverTheFailureRowSays() {
        ProvisioningProgress progress = failedAt(ProvisioningPhaseStep.BIOS_UPDATING);
        ProvisioningHistory open = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING, T.minusMinutes(5),
                ProvisioningHistory.flashTargetMeta("BIOS F47", "F47", 9L, "/redfish/v1/TaskService/Tasks/1"));
        List<ProvisioningHistory> history = List.of(open,
                failureRow(ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningHistory.OPERATOR_ORIGIN_META));

        assertThat(retryPolicy.isBlocked(progress, history)).isTrue();
        assertThat(retryPolicy.blockOf(progress, history))
                .contains(com.example.serverprovision.execution.enums.RetryBlock.FIRMWARE_FLASH);
    }
}
