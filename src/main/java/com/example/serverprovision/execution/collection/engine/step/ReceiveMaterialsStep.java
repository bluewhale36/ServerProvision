package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionTimeouts;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.CollectedMaterials;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.NeedsReview;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.Rejected;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.Stored;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.StoreResult;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.step.FlashAxisStep;
import com.example.serverprovision.global.redfish.RedfishBiosService;
import com.example.serverprovision.global.redfish.RedfishRequestException;
import com.example.serverprovision.global.redfish.RedfishTarget;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 버전을 확인한 수집이 BMC 에서 속성 JSON 과 메뉴 XML 을 받아 그 펌웨어의 자료로 저장한다.
 * 두 파일에는 버전 표식이 없다. 그래서 받기 직전에 BMC 의 BIOS 버전을 다시 읽어 구운 버전일 때만 받는다.
 * BMC 가 답하지 않으면 자료 받기의 시한까지 다음 주기에 다시 받고, 받은 자료를 읽지 못하면 곧바로 닫는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReceiveMaterialsStep implements CollectionStep {

    private final RedfishBiosService redfishBiosService;
    private final BiosCollectionMaterialPort materialPort;
    private final CollectionTimeouts timeouts;

    @Override
    public int order() {
        return 7;
    }

    @Override
    public boolean matches(CollectionContext context) {
        return context.collection().getStage() == BiosCollectionStage.VERIFIED;
    }

    @Override
    public void execute(CollectionContext context) {
        BiosCollection collection = context.collection();
        Optional<String> version = context.provider().readVersion(context.target(), FirmwareAxis.BIOS);
        if (version.isEmpty()) {
            closeIfExpired(context, "BMC 에서 BIOS 버전을 읽지 못했습니다.");
            return;
        }
        if (!FlashAxisStep.sameVersion(version.get(), collection.getTargetVersion())) {
            collection.fail(BiosCollectionFailure.VERSION_MISMATCH,
                    "구운 버전 " + collection.getTargetVersion() + ", 읽은 버전 " + version.get() + ".", context.now());
            log.warn("[collection] {} — 자료를 받기 전에 읽은 버전이 다름 : {}", context.server().getId(), version.get());
            return;
        }
        Optional<CollectedMaterials> received = receive(context);
        if (received.isEmpty()) {
            return;
        }
        settle(context, collection.getBios() == null
                ? new Rejected("펌웨어가 지워졌습니다.")
                : materialPort.store(collection.getBios().getId(), received.get()));
    }

    /** 저장의 결과대로 수집을 닫는다. */
    private static void settle(CollectionContext context, StoreResult result) {
        BiosCollection collection = context.collection();
        switch (result) {
            case Stored stored -> {
                collection.markStored(context.now());
                log.info("[collection] {} — 자료 저장 완료", context.server().getId());
            }
            case NeedsReview review -> {
                collection.closeForReview(review.difference(), context.now());
                log.info("[collection] {} — 승인된 자료와 달라 바꾸지 않음 : {}", context.server().getId(), review.difference());
            }
            case Rejected rejected -> {
                collection.fail(BiosCollectionFailure.MATERIAL_NOT_STORED, rejected.reason(), context.now());
                log.warn("[collection] {} — 받은 자료를 저장하지 않음 : {}", context.server().getId(), rejected.reason());
            }
        }
    }

    /** 자료 둘을 받는다. 받지 못하면 비어 있다. 시한 안이면 다음 주기에 다시 받고, 지났으면 실패로 닫는다. */
    private Optional<CollectedMaterials> receive(CollectionContext context) {
        RedfishTarget target = context.target();
        try {
            String registryJson = redfishBiosService.registry(target).rawJson();
            byte[] setupData = redfishBiosService.setupData(target);
            return Optional.of(new CollectedMaterials(registryJson, setupData, context.now(),
                    context.detail().getBmcIp(), context.server().getId()));
        } catch (RedfishRequestException e) {
            log.debug("[collection] {} — 자료를 받지 못함 : {}", context.server().getId(), e.getMessage());
            closeIfExpired(context, null);
            return Optional.empty();
        }
    }

    private void closeIfExpired(CollectionContext context, String detail) {
        BiosCollection collection = context.collection();
        if (timeouts.isExpired(collection.getWaitSince(), timeouts.materialReceive(), context.now())) {
            collection.fail(BiosCollectionFailure.MATERIAL_FETCH_FAILED, detail, context.now());
            log.warn("[collection] {} — 자료 받기 시한 만료", context.server().getId());
        }
    }
}
