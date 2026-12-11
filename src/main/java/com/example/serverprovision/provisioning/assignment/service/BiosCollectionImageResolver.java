package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.collection.spi.BiosCollectionImagePort;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 프로비저닝의 굽기 해석과 같은 파일 확인을 BIOS 자료 수집에 내준다. */
@Component
@RequiredArgsConstructor
public class BiosCollectionImageResolver implements BiosCollectionImagePort {

    private final FirmwareResolver firmwareResolver;

    @Override
    public AxisResolution resolve(Long biosId, Long boardModelId) {
        return firmwareResolver.resolveBiosIgnoringApproval(biosId, boardModelId);
    }
}
