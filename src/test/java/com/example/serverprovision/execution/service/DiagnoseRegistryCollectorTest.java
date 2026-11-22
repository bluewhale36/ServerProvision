package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.setting.BiosRegistryCapturePort;
import com.example.serverprovision.global.redfish.RedfishTarget;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** S23-2-4 — 진단 시점 레지스트리 채집. 보드 시리얼이 맞을 때만 채집한다(D5). */
class DiagnoseRegistryCollectorTest {

    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final BiosRegistryCapturePort port = mock(BiosRegistryCapturePort.class);
    private final DiagnoseRegistryCollector collector = new DiagnoseRegistryCollector(provider, port);
    private static final UUID ID = UUID.randomUUID();
    private static final RedfishTarget TARGET = new RedfishTarget("10.0.0.9", "SN-1");

    @Test
    @DisplayName("보드 시리얼 일치 — 같은 대상으로 captureIfAbsent 를 부른다")
    void matched_captures() {
        given(provider.verifyIdentity(TARGET, "SN-1")).willReturn(BmcIdentity.MATCHED);

        collector.collect(ID, TARGET);

        verify(port).captureIfAbsent(ID, TARGET);
    }

    @ParameterizedTest
    @EnumSource(value = BmcIdentity.class, names = {"MISMATCHED", "UNREACHABLE"})
    @DisplayName("불일치 · 응답 없음 — 채집하지 않는다(남의 레지스트리를 이 보드로 저장하지 않기 위해)")
    void notMatched_skips(BmcIdentity identity) {
        given(provider.verifyIdentity(TARGET, "SN-1")).willReturn(identity);

        collector.collect(ID, TARGET);

        verify(port, never()).captureIfAbsent(any(), any());
    }
}
