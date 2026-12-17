package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionIdentity;
import com.example.serverprovision.execution.collection.engine.CollectionTimeouts;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 굽지 않고 그만두는 수집의 전원을 되돌린 뒤 닫는다. 꺼진 채로 닫으면 잠금은 풀려도 운영자가 전원을 따로 켜야 한다.
 * 시한까지 켜지 못하면 그 사실을 사유에 덧붙이고 닫는다.
 * 전원 명령 앞에 BMC 신원을 대조한다. 다른 장비가 답하면 그 BMC 로는 켜지 않고 곧바로 닫는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestorePowerStep implements CollectionStep {

    static final String POWER_NOT_RESTORED = "서버 전원을 다시 켜지 못했습니다. 전원을 직접 켜야 합니다.";

    private final CollectionIdentity identity;
    private final RedfishPowerService powerService;
    private final CollectionTimeouts timeouts;

    @Override
    public int order() {
        return 4;
    }

    @Override
    public boolean matches(CollectionContext context) {
        return context.collection().getStage() == BiosCollectionStage.ABORTING;
    }

    @Override
    public void execute(CollectionContext context) {
        BiosCollection collection = context.collection();
        BmcIdentity bmc = identity.of(context);
        if (bmc == BmcIdentity.MATCHED && poweredOn(context)) {
            collection.closeAborted(null, context.now());
            log.info("[collection] {} — 굽지 않고 닫음 : {}", context.server().getId(), collection.getFailure());
            return;
        }
        boolean givenUp = bmc == BmcIdentity.MISMATCHED
                || timeouts.isExpired(collection.getWaitSince(), timeouts.returnLimit(), context.now());
        if (givenUp) {
            collection.closeAborted(POWER_NOT_RESTORED, context.now());
            log.warn("[collection] {} — 전원을 되돌리지 못하고 닫음 : BMC 신원 {}", context.server().getId(), bmc);
        }
    }

    private boolean poweredOn(CollectionContext context) {
        return powerService.powerState(context.target()).powerState() == RedfishPowerState.ON
                || powerService.powerOnAndVerify(context.target()).kind() == PowerControlResult.Kind.VERIFIED;
    }
}
