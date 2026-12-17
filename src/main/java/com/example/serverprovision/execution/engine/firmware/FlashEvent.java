package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.entity.ProvisioningHistory;
import lombok.Getter;

import java.util.Arrays;
import java.util.Optional;
import java.util.function.Function;

/**
 * BIOS 나 BMC 한쪽 굽기의 결과가 아니라 펌웨어 업데이트 단계 전체에서 일어난 사건. 원장에는 커서의 세부 단계 자리에 적히고 사유 코드가 가른다.
 * 여기 없는 사유는 그쪽 굽기의 결과로 읽힌다. 그러면 화면이 그 굽기를 끝난 것으로 보이고 재시도한 뒤 굽지 않는다.
 * 세부 단계 표의 첫 칸에는 단계 이름 대신 사건의 이름이 보인다. 실패로 닫힌 사건의 이름은 그 실패가 닫은 대기의 이름이다.
 */
public enum FlashEvent {

    PHASE_ENTERED(FlashLedger.PHASE_ENTERED, "단계 진입"),
    POWER_OFF(FlashLedger.POWER_OFF, "전원 차단"),
    POWER_ON(FlashLedger.POWER_ON, "전원 투입"),
    /** 옛 재무장 기록. 새로 쓰지 않고, 남은 줄을 전원을 켠 사건으로 읽는다. */
    PXE_REARM(FlashLedger.PXE_REARM, "전원 투입"),
    HOLD_ENTERED(FlashLedger.HOLD_ENTERED, "자원 대기 진입"),
    HOLD_RELEASED(FlashLedger.HOLD_RELEASED, "자원 대기 해제"),
    RETRIED(FlashLedger.RETRIED, "재시도"),
    VERIFIED(FlashLedger.VERIFIED, "반영 확인"),
    BMC_LOST(FlashLedger.BMC_LOST, "BMC 연결 단절"),
    BMC_RECOVERED(FlashLedger.BMC_RECOVERED, "BMC 연결 복구"),
    OPERATOR(ProvisioningHistory.OPERATOR_ORIGIN, "수동 실패 전환"),
    RETURN_TIMEOUT(FlashLedger.RETURN_TIMEOUT, FlashWaitKind.SERVER_RETURN),
    HOLD_EXPIRED(ProvisioningHistory.HOLD_TTL_ORIGIN, FlashWaitKind.RESOURCE_SHORTAGE),
    IDENTITY_MISMATCH(FlashLedger.IDENTITY_MISMATCH, FlashEvent::identityWaitName),
    BMC_UNREACHABLE(FlashLedger.BMC_UNREACHABLE, FlashEvent::identityWaitName);

    /** 원장의 사유 코드. */
    @Getter
    private final String origin;
    private final Function<ProvisioningHistory, String> naming;

    FlashEvent(String origin, String name) {
        this(origin, row -> name);
    }

    FlashEvent(String origin, FlashWaitKind closedWait) {
        this(origin, row -> closedWait.getDescription());
    }

    FlashEvent(String origin, Function<ProvisioningHistory, String> naming) {
        this.origin = origin;
        this.naming = naming;
    }

    /** 그 줄을 세부 단계 표의 첫 칸에 보일 이름. */
    public String nameOf(ProvisioningHistory row) {
        return naming.apply(row);
    }

    /** 사유 코드가 단계 전체의 사건이면 그 사건. */
    public static Optional<FlashEvent> of(String origin) {
        return Arrays.stream(values()).filter(event -> event.origin.equals(origin)).findFirst();
    }

    /**
     * 그 줄이 사건 줄이면 그 사건. 펌웨어 업데이트 단계 자리에 적혔고 굽기 기록이 아니어야 한다.
     * 굽기 기록인지를 먼저 본다. 굽는 중에 BMC 에 닿지 못해 닫힌 굽기 기록도 사유 코드가 신원 확인 실패와 같다.
     */
    public static Optional<FlashEvent> of(ProvisioningHistory row) {
        if (FirmwareAxis.of(row.getStepCode()) == null || row.isFlashRecord()) {
            return Optional.empty();
        }
        return of(row.flashFailureReason());
    }

    /** 신원 확인 실패가 닫은 대기의 이름. 어느 대기였는지 적지 않은 지난 줄은 첫 신원 확인으로 읽는다. */
    private static String identityWaitName(ProvisioningHistory row) {
        return row.flashClosedWait().orElse(FlashWaitKind.BMC_FIRST_CONTACT).getDescription();
    }
}
