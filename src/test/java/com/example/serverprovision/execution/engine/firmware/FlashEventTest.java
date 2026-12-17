package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HF48-3 — 단계 전체의 사건과 그 줄이 세부 단계 표의 첫 칸에 보이는 이름. */
class FlashEventTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 13, 17, 0);

    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();

    @Test
    @DisplayName("사건의 사유는 모두 단계 전체의 사건으로 읽힌다. 굽기 결과의 사유는 아니다. 하나라도 빠지면 그 굽기가 끝난 것으로 읽혀 재시도 뒤 굽지 않는다")
    void everyEventOriginIsPhaseLevel() {
        // 종전의 목록(HF48-2 까지 FlashLedger 가 문자열 집합으로 들던 여덟)이 그대로 들어 있다.
        for (String origin : java.util.List.of("return-timeout", "bmc-identity-mismatch", "bmc-unreachable", "power-off",
                "power-on", "pxe-rearm", "hold-ttl", "operator")) {
            assertThat(FlashLedger.isPhaseLevel(origin)).as(origin).isTrue();
        }
        assertThat(FlashEvent.values()).hasSize(15);   // 종전 여덟에 HF48-3 의 여섯, 단계 진입 하나
        assertThat(FlashLedger.isPhaseLevel("phase-enter")).isTrue();
        assertThat(FlashLedger.isPhaseLevel("hold-enter")).isTrue();
        assertThat(FlashLedger.isPhaseLevel("hold-release")).isTrue();
        assertThat(FlashLedger.isPhaseLevel("retry")).isTrue();
        assertThat(FlashLedger.isPhaseLevel("verify-completed")).isTrue();
        assertThat(FlashLedger.isPhaseLevel("bmc-lost")).isTrue();
        assertThat(FlashLedger.isPhaseLevel("bmc-recovered")).isTrue();

        assertThat(FlashLedger.isPhaseLevel(FlashLedger.FLASH_COMPLETED)).isFalse();
        assertThat(FlashLedger.isPhaseLevel(FlashLedger.FLASH_TIMEOUT)).isFalse();
        assertThat(FlashLedger.isPhaseLevel(FlashLedger.VERIFY_MISMATCH)).isFalse();
        assertThat(FlashLedger.isPhaseLevel(FlashLedger.RESOLVE_SKIPPED)).isFalse();
        assertThat(FlashLedger.isPhaseLevel(FlashLedger.RESOLVE_BLOCKED)).isFalse();
        assertThat(FlashLedger.isPhaseLevel("flash")).isFalse();
    }

    @Test
    @DisplayName("실패가 아닌 사건의 이름: 전원 차단, 전원 투입, 자원 대기 진입과 해제, 재시도, 반영 확인, BMC 연결 단절과 복구")
    void namesOfPlainEvents() {
        assertThat(nameOf(event(FlashLedger.PHASE_ENTERED))).isEqualTo("단계 진입");
        assertThat(nameOf(event(FlashLedger.POWER_OFF))).isEqualTo("전원 차단");
        assertThat(nameOf(event(FlashLedger.POWER_ON))).isEqualTo("전원 투입");
        assertThat(nameOf(event(FlashLedger.PXE_REARM))).isEqualTo("전원 투입");   // 옛 재무장 기록
        assertThat(nameOf(event(FlashLedger.HOLD_ENTERED))).isEqualTo("자원 대기 진입");
        assertThat(nameOf(event(FlashLedger.HOLD_RELEASED))).isEqualTo("자원 대기 해제");
        assertThat(nameOf(event(FlashLedger.RETRIED))).isEqualTo("재시도");
        assertThat(nameOf(event(FlashLedger.VERIFIED))).isEqualTo("반영 확인");
        assertThat(nameOf(event(FlashLedger.BMC_LOST))).isEqualTo("BMC 연결 단절");
        assertThat(nameOf(event(FlashLedger.BMC_RECOVERED))).isEqualTo("BMC 연결 복구");
    }

    @Test
    @DisplayName("실패로 닫힌 사건의 이름은 그 실패가 닫은 대기의 이름이다. 운영자의 실패 전환만 제 이름을 쓴다")
    void failedEventsAreNamedAfterTheWaitTheyClosed() {
        assertThat(nameOf(failure(ProvisioningHistory.flashOutcomeMeta(FlashLedger.RETURN_TIMEOUT, "돌아오지 않았습니다."))))
                .isEqualTo("서버 복귀");
        assertThat(nameOf(failure(ProvisioningHistory.holdTtlMeta("BMC=MARKER_MISSING", Duration.ofHours(48)))))
                .isEqualTo("자원 대기");
        assertThat(nameOf(failure(ProvisioningHistory.OPERATOR_ORIGIN_META))).isEqualTo("수동 실패 전환");

        assertThat(nameOf(failure(ProvisioningHistory.flashOutcomeMeta(FlashLedger.BMC_UNREACHABLE, "닿지 못했습니다.",
                FlashWaitKind.BMC_FIRST_CONTACT)))).isEqualTo("BMC 신원 확인");
        assertThat(nameOf(failure(ProvisioningHistory.flashOutcomeMeta(FlashLedger.BMC_UNREACHABLE, "닿지 못했습니다.",
                FlashWaitKind.BMC_RECONTACT)))).isEqualTo("BMC 신원 재확인");
        assertThat(nameOf(failure(ProvisioningHistory.flashOutcomeMeta(FlashLedger.IDENTITY_MISMATCH, "다른 장비입니다.",
                FlashWaitKind.BMC_RECONTACT)))).isEqualTo("BMC 신원 재확인");
    }

    @Test
    @DisplayName("어느 대기에서 닫혔는지 적지 않은 지난 줄의 신원 확인 실패는 'BMC 신원 확인' 으로 읽는다")
    void identityFailureWithoutTheWaitFallsBackToFirstContact() {
        assertThat(nameOf(failure(ProvisioningHistory.flashOutcomeMeta(FlashLedger.BMC_UNREACHABLE, "닿지 못했습니다."))))
                .isEqualTo("BMC 신원 확인");
        assertThat(nameOf(failure(ProvisioningHistory.flashOutcomeMeta(FlashLedger.IDENTITY_MISMATCH, "다른 장비입니다."))))
                .isEqualTo("BMC 신원 확인");
    }

    @Test
    @DisplayName("굽는 중에 BMC 에 닿지 못해 닫힌 굽기 기록은 사건 줄이 아니다. 사유 코드는 신원 확인 실패와 같지만 굽기 기록이다")
    void aFlashRecordClosedAsUnreachableIsNotAnEvent() {
        ProvisioningHistory flash = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/redfish/v1/TaskService/Tasks/2"));
        flash.closeFlash(ProvisioningStatus.FAILED, FlashLedger.BMC_UNREACHABLE, "펌웨어 업데이트가 실패했습니다.", T.plusMinutes(30));

        assertThat(flash.isFlashRecord()).isTrue();
        assertThat(FlashEvent.of(flash)).isEmpty();
    }

    @Test
    @DisplayName("다른 단계의 줄은 사유가 같아도 사건 줄이 아니다. 그 단계의 세부 단계 이름이 멈춘 자리를 말한다")
    void rowsOfOtherPhasesAreNotEvents() {
        ProvisioningHistory operatorAtRaid = ProvisioningHistory.instant(server, ProvisioningPhaseStep.RAID_APPLYING,
                ProvisioningStatus.FAILED, ProvisioningHistory.OPERATOR_ORIGIN_META, T);
        ProvisioningHistory holdExpiredAtNetwork = ProvisioningHistory.instant(server, ProvisioningPhaseStep.NETWORK_ALLOCATING,
                ProvisioningStatus.FAILED, ProvisioningHistory.holdTtlMeta("x", Duration.ofHours(48)), T);

        assertThat(FlashEvent.of(operatorAtRaid)).isEmpty();
        assertThat(FlashEvent.of(holdExpiredAtNetwork)).isEmpty();
    }

    @Test
    @DisplayName("굽기 결과의 줄(건너뜀, 반영 불일치)은 사건 줄이 아니다")
    void axisResultsAreNotEvents() {
        ProvisioningHistory skipped = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.SKIPPED, ProvisioningHistory.flashOutcomeMeta(FlashLedger.RESOLVE_SKIPPED, "승인되지 않았습니다."), T);
        ProvisioningHistory mismatch = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BMC_UPDATING,
                ProvisioningStatus.FAILED, ProvisioningHistory.flashOutcomeMeta(FlashLedger.VERIFY_MISMATCH, "다릅니다."), T);

        assertThat(FlashEvent.of(skipped)).isEmpty();
        assertThat(FlashEvent.of(mismatch)).isEmpty();
    }

    @Test
    @DisplayName("대기 종류의 화면 이름")
    void waitKindDescriptions() {
        assertThat(FlashWaitKind.BMC_FIRST_CONTACT.getDescription()).isEqualTo("BMC 신원 확인");
        assertThat(FlashWaitKind.FLASHING.getDescription()).isEqualTo("펌웨어 굽기");
        assertThat(FlashWaitKind.BMC_RECONTACT.getDescription()).isEqualTo("BMC 신원 재확인");
        assertThat(FlashWaitKind.SERVER_RETURN.getDescription()).isEqualTo("서버 복귀");
        assertThat(FlashWaitKind.RESOURCE_SHORTAGE.getDescription()).isEqualTo("자원 대기");
        assertThat(FlashWaitKind.ofName("SERVER_RETURN")).contains(FlashWaitKind.SERVER_RETURN);
        assertThat(FlashWaitKind.ofName(null)).isEmpty();
        assertThat(FlashWaitKind.ofName("NO_SUCH_WAIT")).isEmpty();
    }

    private ProvisioningHistory event(String origin) {
        return ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING, ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(origin, "사건"), T);
    }

    private ProvisioningHistory failure(String meta) {
        return ProvisioningHistory.instant(server, ProvisioningPhaseStep.BMC_UPDATING, ProvisioningStatus.FAILED, meta, T);
    }

    private static String nameOf(ProvisioningHistory row) {
        return FlashEvent.of(row).map(event -> event.nameOf(row)).orElse(null);
    }
}
