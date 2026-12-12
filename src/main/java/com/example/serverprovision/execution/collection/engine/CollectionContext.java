package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.global.redfish.RedfishTarget;

import java.time.LocalDateTime;

/** 수집 실행기의 한 주기가 보는 것. 수집 기록, 그 서버와 상세, 굽기 제공자, 주기의 시각이다. */
public record CollectionContext(BiosCollection collection, GuestServer server, GuestServerDetail detail,
                                FirmwareUpdateProvider provider, LocalDateTime now) {

    public RedfishTarget target() {
        return new RedfishTarget(detail == null || detail.getBmcIp() == null ? null : detail.getBmcIp().value(),
                detail == null ? null : detail.getBoardSerial());
    }

    /** 굽기를 마친 뒤에 서버가 부팅해 왔는가. 접촉 시각은 진단 환경의 주기 접촉이 올리므로 부팅 도착 시각으로 본다. */
    public boolean serverReturned() {
        LocalDateTime flashed = collection.getFlashFinishedAt();
        return flashed != null && server.getLastBootAt() != null && server.getLastBootAt().isAfter(flashed);
    }
}
