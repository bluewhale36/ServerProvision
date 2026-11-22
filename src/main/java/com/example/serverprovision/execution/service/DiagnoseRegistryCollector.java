package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.setting.BiosRegistryCapturePort;
import com.example.serverprovision.global.redfish.RedfishTarget;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 진단 뒤 BMC 가 표준 자격으로 열리면 그 자리에서 BIOS 레지스트리를 채집한다(S23-2-4).
 * 표준 계정은 모든 BMC 가 같아서, 낡은 BMC 주소가 다른 서버를 가리키면 남의 레지스트리가 이 보드로 저장된다.
 * 그래서 채집 전에 보드 시리얼을 대조한다(D5).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DiagnoseRegistryCollector {

    private final FirmwareUpdateProvider firmwareUpdateProvider;
    private final BiosRegistryCapturePort registryCapturePort;

    public void collect(UUID serverId, RedfishTarget target) {
        BmcIdentity identity = firmwareUpdateProvider.verifyIdentity(target, target.boardSerial());
        if (identity != BmcIdentity.MATCHED) {
            log.info("[registry] {} — BMC 신원 확인 {}, 채집하지 않는다", serverId, identity);
            return;
        }
        registryCapturePort.captureIfAbsent(serverId, target);
    }
}
