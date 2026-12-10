package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.engine.CollectionTimeouts;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.enums.DiscoveryStage;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.global.redfish.RedfishTarget;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.springframework.mock.env.MockEnvironment;

import java.time.LocalDateTime;
import java.util.UUID;

/** 실행기의 행 테스트가 함께 쓰는 주기의 재료. 시한은 기본값이다(굽기 15 분, 복귀 20 분, 버전 유예 3 분, 전원 꺼짐 확인 3 분). */
final class CollectionStepFixtures {

    static final RedfishTarget TARGET = new RedfishTarget("10.10.0.51", "BOARD-SERIAL");

    private CollectionStepFixtures() {
    }

    static CollectionTimeouts timeouts() {
        MockEnvironment environment = new MockEnvironment();
        return new CollectionTimeouts(new FlashTimeoutPolicy(environment), environment);
    }

    static GuestServerDetail detail(GuestServer server, BoardModel board) {
        return GuestServerDetail.builder().id(UUID.randomUUID()).guestServer(server).boardModel(board)
                .boardSerial("BOARD-SERIAL").discoveryStage(DiscoveryStage.DIAGNOSTIC_ENRICHED)
                .bmcIp(IpAddressVO.of("10.10.0.51")).build();
    }

    static CollectionContext context(BiosCollection collection, GuestServerDetail detail,
                                     FirmwareUpdateProvider provider, LocalDateTime now) {
        return new CollectionContext(collection, collection.getGuestServer(), detail, provider, now);
    }
}
