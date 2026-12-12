package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.NeedsReview;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.Rejected;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.Stored;
import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort;
import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort.CollectedMaterials;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.global.redfish.RedfishBiosService;
import com.example.serverprovision.global.redfish.RedfishError;
import com.example.serverprovision.global.redfish.RedfishRegistry;
import com.example.serverprovision.global.redfish.RedfishRequestException;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.Optional;

import static com.example.serverprovision.execution.collection.engine.step.CollectionStepFixtures.TARGET;
import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.awaitingReturn;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** 7 행. 버전을 확인한 수집이 BMC 에서 자료 둘을 받아 저장한다. 받지 못하면 시한까지 다시 받고, 읽지 못하면 곧바로 닫는다. */
class ReceiveMaterialsStepTest {

    /** 버전을 확인한 때. 자료 받기의 시한(3 분)은 이때부터 잰다. */
    private static final LocalDateTime VERIFIED_AT = T0.plusMinutes(6);
    private static final byte[] SETUP_DATA = {(byte) 0xFF, (byte) 0xFE, 0x3C, 0x00};

    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final RedfishBiosService redfish = mock(RedfishBiosService.class);
    private final BiosCollectionMaterialPort port = mock(BiosCollectionMaterialPort.class);
    private final ReceiveMaterialsStep step = new ReceiveMaterialsStep(redfish, port, CollectionStepFixtures.timeouts());

    private final GuestServer server = server();
    private final BoardModel board = board();
    private final GuestServerDetail detail = CollectionStepFixtures.detail(server, board);
    private final BiosCollection collection = verified();

    private BiosCollection verified() {
        BiosCollection opened = awaitingReturn(server, firmware(board));
        opened.markVerified("F47", VERIFIED_AT);
        return opened;
    }

    private void versionIs(String version) {
        given(provider.readVersion(TARGET, FirmwareAxis.BIOS)).willReturn(Optional.ofNullable(version));
    }

    private void bmcServesBoth() {
        given(redfish.registry(TARGET)).willReturn(new RedfishRegistry("BiosAttributeRegistry", "/r.json", "{\"a\":1}"));
        given(redfish.setupData(TARGET)).willReturn(SETUP_DATA);
    }

    private CollectionContext at(LocalDateTime now) {
        return CollectionStepFixtures.context(collection, detail, provider, now);
    }

    @Test
    @DisplayName("버전 확인 완료 단계의 수집만 맡는다")
    void matchesOnlyVerified() {
        assertThat(step.matches(at(VERIFIED_AT))).isTrue();
        assertThat(step.matches(CollectionStepFixtures.context(awaitingReturn(server, firmware(board)), detail, provider, T0)))
                .isFalse();
    }

    @Test
    @DisplayName("버전이 구운 버전이면 자료 둘을 받아 창구에 넘기고 자료 저장 완료로 닫는다. 받은 때, BMC 주소, 서버를 함께 넘긴다")
    void storesBoth() {
        versionIs("f47 ");
        bmcServesBoth();
        given(port.store(eq(47L), any())).willReturn(new Stored());

        step.execute(at(VERIFIED_AT.plusSeconds(10)));

        ArgumentCaptor<CollectedMaterials> sent = ArgumentCaptor.forClass(CollectedMaterials.class);
        verify(port).store(eq(47L), sent.capture());
        assertThat(sent.getValue().registryJson()).isEqualTo("{\"a\":1}");
        assertThat(sent.getValue().setupData()).isEqualTo(SETUP_DATA);
        assertThat(sent.getValue().capturedAt()).isEqualTo(VERIFIED_AT.plusSeconds(10));
        assertThat(sent.getValue().bmcIp()).isEqualTo(detail.getBmcIp());
        assertThat(sent.getValue().guestServerId()).isEqualTo(server.getId());
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.STORED);
        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.SUCCEEDED);
        assertThat(collection.getActiveServerId()).isNull();
    }

    @Test
    @DisplayName("받기 직전에 읽은 버전이 다르면 자료를 받지 않고 버전 불일치로 닫는다. 두 파일에 버전 표식이 없기 때문이다")
    void versionChangedBeforeReceiving() {
        versionIs("F99");

        step.execute(at(VERIFIED_AT.plusSeconds(10)));

        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.VERSION_MISMATCH);
        assertThat(collection.getFailureDetail()).isEqualTo("구운 버전 F47, 읽은 버전 F99.");
        assertThat(collection.isLockedFailure()).isTrue();
        verifyNoInteractions(redfish, port);
    }

    @Test
    @DisplayName("버전을 읽지 못하면 시한 안에서는 닫지 않고 기다린다. 시한이 지나면 자료 받기 실패로 닫는다")
    void versionUnreadable() {
        versionIs(null);

        step.execute(at(VERIFIED_AT.plusMinutes(2)));
        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.VERIFIED);

        step.execute(at(VERIFIED_AT.plusMinutes(4)));
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.MATERIAL_FETCH_FAILED);
        assertThat(collection.isRetryable()).isTrue();
        verifyNoInteractions(redfish, port);
    }

    @Test
    @DisplayName("메뉴 XML 을 받지 못하면 속성 JSON 을 받았어도 저장하지 않는다. 시한 안에서는 다음 주기에 다시 받는다")
    void setupDataUnavailable_waits() {
        versionIs("F47");
        given(redfish.registry(TARGET)).willReturn(new RedfishRegistry("BiosAttributeRegistry", "/r.json", "{\"a\":1}"));
        given(redfish.setupData(TARGET)).willThrow(new RedfishRequestException(RedfishError.NOT_FOUND, "GET SetupData.xml", null));

        step.execute(at(VERIFIED_AT.plusMinutes(1)));

        assertThat(collection.isRunning()).isTrue();
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.VERIFIED);
        verify(port, never()).store(any(), any());
    }

    @Test
    @DisplayName("자료 받기의 시한이 지나도록 받지 못하면 자료 받기 실패로 닫는다. 서버를 잠그지 않고 재시도할 수 있다")
    void unavailableUntilLimit() {
        versionIs("F47");
        given(redfish.registry(TARGET)).willThrow(new RedfishRequestException(RedfishError.CONNECT_FAILED, "GET Bios", null));

        step.execute(at(VERIFIED_AT.plusMinutes(4)));

        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.FAILED);
        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.MATERIAL_FETCH_FAILED);
        assertThat(collection.isLockedFailure()).isFalse();
        assertThat(collection.isRetryable()).isTrue();
        verify(port, never()).store(any(), any());
    }

    @Test
    @DisplayName("창구가 저장을 거절하면 기다리지 않고 닫는다. 까닭을 상세로 남긴다")
    void storeRejected() {
        versionIs("F47");
        bmcServesBoth();
        given(port.store(eq(47L), any())).willReturn(new Rejected("메뉴 XML 을 읽을 수 없습니다."));

        step.execute(at(VERIFIED_AT.plusSeconds(10)));

        assertThat(collection.getFailure()).isEqualTo(BiosCollectionFailure.MATERIAL_NOT_STORED);
        assertThat(collection.getFailureDetail()).isEqualTo("메뉴 XML 을 읽을 수 없습니다.");
        assertThat(collection.isRetryable()).isTrue();
    }

    @Test
    @DisplayName("창구가 승인된 자료와 다르다고 답하면 실패가 아닌 '확인 필요' 로 닫는다. 무엇이 다른지를 상세로 남기고 서버를 잠그지 않는다")
    void needsReview() {
        versionIs("F47");
        bmcServesBoth();
        given(port.store(eq(47L), any())).willReturn(new NeedsReview("속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 1개가 있습니다."));

        step.execute(at(VERIFIED_AT.plusSeconds(10)));

        assertThat(collection.getOutcome()).isEqualTo(BiosCollectionOutcome.NEEDS_REVIEW);
        assertThat(collection.getStage()).isEqualTo(BiosCollectionStage.VERIFIED);
        assertThat(collection.getFailure()).isNull();
        assertThat(collection.getFailureDetail()).isEqualTo("속성 JSON 이 승인된 자료와 다릅니다. 바뀐 속성 1개가 있습니다.");
        assertThat(collection.isLockedFailure()).isFalse();
        assertThat(collection.isRetryable()).isTrue();
        assertThat(collection.getActiveBiosId()).isNull();
    }
}
