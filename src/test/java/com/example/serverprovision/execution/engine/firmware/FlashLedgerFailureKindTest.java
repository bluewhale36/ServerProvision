package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.enums.RetryBlock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HF44. 펌웨어 단계의 실패 행을 재시도에 대한 종류로 읽는다. 같은 사유 코드가 굽기 전과 굽는 중에 함께 쓰이므로
 * 사유 코드만으로 가르지 않고 그 행이 굽기 기록인지를 함께 본다.
 */
class FlashLedgerFailureKindTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 8, 9, 0);
    private static final String TASK = "/redfish/v1/TaskService/Tasks/1";

    private final GuestServer server = GuestServer.builder()
            .id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();

    /** 그 자리에서 적는 단발 실패 행. 신원 확인, 전원 투입, 버전 확인이 이렇게 적는다. */
    private ProvisioningHistory instantFailure(String reason) {
        return ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningStatus.FAILED,
                ProvisioningHistory.flashOutcomeMeta(reason, "사유"), T);
    }

    /** 열어 둔 굽기 기록을 실패로 닫은 행. 작업 경로는 요청이 받아들여졌을 때만 있다. */
    private ProvisioningHistory closedFlashRecord(String reason, String taskPath) {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING, T.minusMinutes(5),
                ProvisioningHistory.flashTargetMeta("BIOS F47", "F47", 9L, taskPath));
        row.closeFlash(ProvisioningStatus.FAILED, reason, "사유", T);
        return row;
    }

    @ParameterizedTest
    @ValueSource(strings = {FlashLedger.RETURN_TIMEOUT, FlashLedger.IDENTITY_MISMATCH, FlashLedger.BMC_UNREACHABLE})
    @DisplayName("단발 행의 복귀 시한 만료, BMC 신원 불일치, BMC 미도달은 이어 갈 수 있다. 굽기 전이나 다 구운 뒤의 실패다")
    void instantRow_resumableReasons(String reason) {
        assertThat(FlashLedger.failureKindOf(instantFailure(reason))).isEqualTo(FirmwareFailureKind.RESUMABLE);
    }

    @Test
    @DisplayName("자원 대기 시한 만료는 이어 갈 수 있다. 한 번도 굽지 않았다")
    void holdTtl_isResumable() {
        ProvisioningHistory row = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningStatus.FAILED,
                "{\"origin\":\"hold-ttl\",\"ttl\":\"PT30M\",\"shortage\":\"bios:FILE_MISSING\",\"detail\":\"\"}", T);

        assertThat(FlashLedger.failureKindOf(row)).isEqualTo(FirmwareFailureKind.RESUMABLE);
    }

    @Test
    @DisplayName("굽기 기록을 닫은 BMC 미도달은 굽는 중의 실패다. 단발 행과 사유 코드가 같아도 이어 갈 수 없다")
    void flashRecord_unreachable_isUncertain() {
        assertThat(FlashLedger.failureKindOf(closedFlashRecord(FlashLedger.BMC_UNREACHABLE, TASK)))
                .isEqualTo(FirmwareFailureKind.FLASH_UNCERTAIN);
    }

    @Test
    @DisplayName("요청이 거절된 굽기 기록은 굽지 못한 실패다. 작업 경로가 없다")
    void flashRecord_rejectedRequest_isNotFlashed() {
        assertThat(FlashLedger.failureKindOf(closedFlashRecord(FlashLedger.FLASH_EXCEPTION, null)))
                .isEqualTo(FirmwareFailureKind.NOT_FLASHED);
    }

    @Test
    @DisplayName("작업이 실패로 끝난 굽기 기록은 굽는 중의 실패다. 거절과 사유 코드가 같아도 작업 경로가 있다")
    void flashRecord_taskFailed_isUncertain() {
        assertThat(FlashLedger.failureKindOf(closedFlashRecord(FlashLedger.FLASH_EXCEPTION, TASK)))
                .isEqualTo(FirmwareFailureKind.FLASH_UNCERTAIN);
    }

    @Test
    @DisplayName("굽기 시한 초과와 결과 불명은 굽는 중의 실패다. 결과 불명은 작업 경로가 없어도 굽지 못한 실패로 읽지 않는다")
    void flashRecord_timeoutAndUnsettled_areUncertain() {
        assertThat(FlashLedger.failureKindOf(closedFlashRecord(FlashLedger.FLASH_TIMEOUT, TASK)))
                .isEqualTo(FirmwareFailureKind.FLASH_UNCERTAIN);
        assertThat(FlashLedger.failureKindOf(closedFlashRecord(FlashLedger.FLASH_UNSETTLED, null)))
                .isEqualTo(FirmwareFailureKind.FLASH_UNCERTAIN);
    }

    @Test
    @DisplayName("버전 불일치와 모르는 사유, 사유가 없는 행은 굽기 결과를 알 수 없는 실패다. 모르면 막는다")
    void unknown_isUncertain() {
        assertThat(FlashLedger.failureKindOf(instantFailure(FlashLedger.VERIFY_MISMATCH)))
                .isEqualTo(FirmwareFailureKind.FLASH_UNCERTAIN);
        assertThat(FlashLedger.failureKindOf(instantFailure("something-new")))
                .isEqualTo(FirmwareFailureKind.FLASH_UNCERTAIN);
        assertThat(FlashLedger.failureKindOf(ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED, null, T))).isEqualTo(FirmwareFailureKind.FLASH_UNCERTAIN);
    }

    @Test
    @DisplayName("종류마다 재시도를 막는 사유를 가진다. 이어 갈 수 있으면 없고, 선언 순서가 엄한 정도다")
    void kindCarriesItsRetryBlock() {
        assertThat(FirmwareFailureKind.RESUMABLE.retryBlock()).isEmpty();
        assertThat(FirmwareFailureKind.NOT_FLASHED.retryBlock()).contains(RetryBlock.FIRMWARE_NOT_FLASHED);
        assertThat(FirmwareFailureKind.FLASH_UNCERTAIN.retryBlock()).contains(RetryBlock.FIRMWARE_FLASH);
        assertThat(FirmwareFailureKind.values()).containsExactly(FirmwareFailureKind.RESUMABLE,
                FirmwareFailureKind.NOT_FLASHED, FirmwareFailureKind.FLASH_UNCERTAIN);
    }

    @Test
    @DisplayName("HF48-1 운영자의 수동 실패 전환 행은 이어 갈 수 있다. 이 단계에서는 장비에 명령을 보내기 전에만 그만둘 수 있다")
    void operatorStop_isResumable() {
        ProvisioningHistory row = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningStatus.FAILED,
                ProvisioningHistory.OPERATOR_ORIGIN_META, T);

        assertThat(FlashLedger.failureKindOf(row)).isEqualTo(FirmwareFailureKind.RESUMABLE);
        assertThat(FlashLedger.isPhaseLevel(row.flashFailureReason())).isTrue();
    }
}
