package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionTimeouts;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** 굽기를 마친 서버의 전원을 켠다. 이미 켜져 있으면 넣지 않고 돌아오기를 기다리는 단계로 넘긴다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class PowerOnCollectionStep implements CollectionStep {

    private final BmcIdentityProbe identityProbe;
    private final RedfishPowerService powerService;
    private final CollectionTimeouts timeouts;

    @Override
    public int order() {
        return 5;
    }

    @Override
    public boolean matches(CollectionContext context) {
        return context.collection().getStage() == BiosCollectionStage.FLASHED;
    }

    @Override
    public void execute(CollectionContext context) {
        BiosCollection collection = context.collection();
        boolean expired = timeouts.isExpired(collection.getWaitSince(), timeouts.returnLimit(), context.now());
        BmcIdentity identity = identityProbe.probe(context.provider(), context.target(),
                context.detail().getBoardSerial(), context.detail(), "collection");
        if (identity != BmcIdentity.MATCHED) {
            if (expired) {
                collection.fail(BiosCollectionFailure.BMC_UNREACHABLE_AFTER_FLASH, null, context.now());
            }
            return;
        }
        if (powerService.powerState(context.target()).powerState() == RedfishPowerState.ON) {
            collection.markAwaitingReturn(collection.getPoweredOnAt());
            return;
        }
        PowerControlResult on = powerService.powerOnAndVerify(context.target());
        if (on.kind() == PowerControlResult.Kind.VERIFIED) {
            collection.markAwaitingReturn(context.now());
            log.info("[collection] {} — 굽기 마침, 전원 투입", context.server().getId());
        } else if (expired) {
            collection.fail(BiosCollectionFailure.RETURN_TIMEOUT, on.message(), context.now());
        }
    }
}
