package com.example.serverprovision.execution.engine.firmware.step;

import com.example.serverprovision.execution.engine.firmware.BmcIdentityGuard;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 6 · 7행 — 축이 전부 끝났고 게스트가 아직 돌아오지 않았다(E2-2 §5). 전원을 넣고 기다린다.
 *
 * <p>두 행을 한자리에 둔 것은 <b>같은 상황의 두 얼굴</b>이기 때문이다. 전원을 넣었는지 여부를 따로
 * 기록하지 않고 <b>멱등</b>으로 다룬다 — 현재 전원 상태를 먼저 읽어 이미 켜져 있으면 넣지 않는다.
 * 그래서 진행 상태를 담는 컬럼이 하나도 늘지 않는다.</p>
 *
 * <p><b>이 자리가 시퀀스에서 가장 위험하다.</b> 직전 구간이 BMC 를 구운 직후이고, BMC 는 그때 스스로
 * 재기동하며 5~10분 사라졌다 돌아온다 — 이 시퀀스에서 주소가 바뀔 가능성이 가장 높은 순간이다.
 * 전원 투입은 되돌릴 수 없는 조작이므로 신원을 먼저 확인한다(D-11).</p>
 *
 * <p>HF24 — 다음 부팅을 무장하지 않고 전원만 넣는다. 빈 디스크의 서버는 공장 부트 순서대로 네트워크로 부팅해 돌아오고,
 * 굽기 뒤 BIOS 가 스스로 하는 재시작도 끊지 않고 기다린다. 복귀 시한을 넘기면 실패로 닫는다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PowerOnStep implements FlashStep {

    private final BmcIdentityGuard identityGuard;
    private final RedfishPowerService powerService;
    private final FlashTimeoutPolicy timeoutPolicy;
    private final FlashLedger ledger;

    /** 복귀 시한 실패의 사유. 재사용 서버는 굽기 뒤 디스크의 OS 로 올라가 이 실패가 나므로 확인할 자리를 함께 적는다. */
    public static final String RETURN_TIMEOUT_DETAIL =
            "전원을 켠 뒤 시한 안에 서버가 돌아오지 않았습니다. 부팅 순서에서 PXE 부팅이 디스크보다 앞서는지 확인해야 합니다.";

    @Override
    public int order() {
        return 6;
    }

    @Override
    public boolean matches(FlashContext context) {
        return context.nextUntouchedAxis().isEmpty() && !context.guestReturned();
    }

    @Override
    public void execute(FlashContext context) {
        if (timeoutPolicy.isExpired(context.returnWaitSince(), timeoutPolicy.returnLimit(), context.now())) {
            ledger.failAtCursor(context.server(), context.progress(), FlashLedger.RETURN_TIMEOUT,
                    RETURN_TIMEOUT_DETAIL, context.now());
            return;
        }
        if (!identityGuard.confirm(context, FirmwareAxis.of(context.progress().getCurrentStep()))) {
            return;
        }
        if (powerService.powerState(context.target()).powerState() == RedfishPowerState.ON) {
            return;   // 이미 켜져 있다 — 복귀 시한까지 돌아오기를 기다린다
        }
        PowerControlResult result = powerService.powerOnAndVerify(context.target());
        if (result.kind() == PowerControlResult.Kind.VERIFIED) {
            // 되돌릴 수 없는 일회 사건의 감사 기록(E2-4 Q4).
            ledger.instantPower(context.server(), context.progress().getCurrentStep(),
                    FlashLedger.POWER_ON, result.message(), context.now());
        }
        log.info("[flash] {} — 굽기 완료, 전원 투입 : {}", context.server().getId(), result.message());
    }
}
