package com.example.serverprovision.execution.engine.firmware.step;

import com.example.serverprovision.execution.engine.firmware.BmcIdentityGuard;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishResetType;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 4행 — 집행 착수(E2-2 §5). 커서를 첫 축에 놓고 <b>전원을 끈다.</b>
 *
 * <p>flash 중 게스트 전원은 꺼져 있어야 한다 — 전원 선은 유지되므로 BMC 는 대기 전력으로 살아 있고,
 * 그래서 굽는 일 자체는 계속된다. 전원 왕복은 phase 수준에서 <b>한 번씩</b>이며, 축마다 왕복하면
 * 재부팅이 두 번이 되어 시간과 벽돌 위험 구간이 함께 는다.</p>
 *
 * <p>전원 끄기는 되돌릴 수 없는 조작이므로 신원을 먼저 확인한다(D-11).</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BeginFlashStep implements FlashStep {

    private final BmcIdentityGuard identityGuard;
    private final ProvisioningProgressRepository progressRepository;
    private final RedfishPowerService powerService;
    private final FlashLedger ledger;

    @Override
    public int order() {
        return 4;
    }

    @Override
    public boolean matches(FlashContext context) {
        return context.beforeStart();
    }

    @Override
    public void execute(FlashContext context) {
        FirmwareAxis first = FirmwareAxis.values()[0];
        if (!identityGuard.confirm(context, first)) {
            return;
        }
        context.progress().positionAt(first.getStep(), context.now());
        // 착수 전에는 운영자가 수동 실패 전환이나 회수로 그만둘 수 있다. 그쪽이 먼저 커밋했으면 여기서 버전 충돌로 멈춰
        // 전원 차단이 나가지 않는다. 전원 차단은 되돌릴 수 없어 커밋까지 미루지 않고 지금 확인한다.
        progressRepository.flush();
        PowerControlResult off = powerService.reset(context.target(), RedfishResetType.FORCE_OFF);
        if (off.kind() == PowerControlResult.Kind.SENT) {
            // 되돌릴 수 없는 일회 사건의 감사 기록(E2-4 Q4). 화면 경로의 "[상태 조회] …" 안내가 원장에 남으면
            // 운영자가 누른 것처럼 읽히므로 이 자리의 문장을 따로 둔다(CP5 F-7).
            ledger.instantPower(context.server(), first.getStep(), FlashLedger.POWER_OFF,
                    powerOffDetail(context), context.now());
        }
        log.info("[flash] {} — 집행 착수, 전원 차단", context.server().getId());
    }

    /** 굽기 전에 끈 전원은 굽는 동안 꺼 둔다. */
    static final String POWER_OFF_FOR_FLASH = "전원을 껐습니다. 굽는 동안 꺼진 채로 둡니다.";
    /** 재시도에서 앞 시도가 이미 모두 구웠으면 굽지 않고 다시 켠다. 끈 것은 서버를 PXE 로 돌아오게 하려는 것이다. */
    static final String POWER_OFF_FOR_RETURN = "전원을 껐습니다. 구울 펌웨어가 남지 않아 다시 켭니다.";

    /** 전원 차단 줄의 문장. 이번 집행에서 구울 펌웨어가 남았는지로 고른다. 화면의 '전원을 곧 켭니다' 와 같은 판정이다(HF59). */
    private static String powerOffDetail(FlashContext context) {
        return context.nextAxisToFlash().isPresent() ? POWER_OFF_FOR_FLASH : POWER_OFF_FOR_RETURN;
    }
}
