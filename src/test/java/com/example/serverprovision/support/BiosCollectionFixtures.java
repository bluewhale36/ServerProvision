package com.example.serverprovision.support;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;

import java.time.LocalDateTime;
import java.util.UUID;

/** BIOS 자료 수집 테스트가 함께 쓰는 서버, 펌웨어, 수집 기록. */
public final class BiosCollectionFixtures {

    public static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 7, 10, 0);
    public static final String ADMIN_NAME = "kim.admin";

    private BiosCollectionFixtures() {
    }

    public static GuestServer server() {
        return GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    }

    public static BoardModel board() {
        return BiosMaterialFixtures.board(5L, "MS73-HB1");
    }

    /** 미승인이고 활성인 펌웨어 F47. */
    public static BoardBIOS firmware(BoardModel board) {
        return BiosMaterialFixtures.firmware(47L, board, "F47");
    }

    public static BiosCollection requested(GuestServer server, BoardBIOS bios) {
        return BiosCollection.request(server, bios, ADMIN_NAME, T0);
    }

    /** 굽기 시작까지 간 수집. 작업 경로는 아직 없다. */
    public static BiosCollection flashing(GuestServer server, BoardBIOS bios) {
        BiosCollection collection = requested(server, bios);
        collection.markPoweredOff(T0.plusSeconds(10));
        collection.markFlashStarted(T0.plusSeconds(20));
        return collection;
    }

    /** 굽기를 마친 수집. */
    public static BiosCollection flashed(GuestServer server, BoardBIOS bios) {
        BiosCollection collection = flashing(server, bios);
        collection.assignFlashTask("/redfish/v1/TaskService/TaskMonitors/14");
        collection.markFlashFinished(T0.plusMinutes(2));
        return collection;
    }

    /** 전원을 넣고 서버가 돌아오기를 기다리는 수집. */
    public static BiosCollection awaitingReturn(GuestServer server, BoardBIOS bios) {
        BiosCollection collection = flashed(server, bios);
        collection.markAwaitingReturn(T0.plusMinutes(2).plusSeconds(10));
        return collection;
    }

    /** 버전을 확인하고 자료 받기를 기다리는 수집. */
    public static BiosCollection verified(GuestServer server, BoardBIOS bios) {
        BiosCollection collection = awaitingReturn(server, bios);
        collection.markVerified(bios.getVersion(), T0.plusMinutes(10));
        return collection;
    }

    /** 받은 자료가 승인된 자료와 달라 '확인 필요' 로 닫힌 수집. */
    public static BiosCollection needsReview(GuestServer server, BoardBIOS bios) {
        BiosCollection collection = verified(server, bios);
        collection.closeForReview("속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 1개가 있습니다.", T0.plusMinutes(11));
        return collection;
    }
}
