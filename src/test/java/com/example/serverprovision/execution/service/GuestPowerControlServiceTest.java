package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.IdentityCheck;
import com.example.serverprovision.execution.engine.firmware.IdentityFailure;
import com.example.serverprovision.execution.exception.DisruptiveActionRejectedException;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishError;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.global.redfish.RedfishResetType;
import com.example.serverprovision.global.redfish.RedfishTarget;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** 운영자의 전원 조작과 상태 조회는 BMC 신원이 맞을 때만 나간다. 맞지 않으면 요청 없이 사유를 실패 결과로 돌려준다. */
@ExtendWith(MockitoExtension.class)
class GuestPowerControlServiceTest {

    private static final UUID ID = UUID.fromString("6a3f8a34-0000-0000-0000-000000000050");
    private static final String SERIAL = "BOARD-SERIAL-A";
    private static final RedfishTarget TARGET = new RedfishTarget("192.0.2.10", SERIAL);

    @Mock GuestServerQueryService queryService;
    @Mock FirmwareUpdateProvider provider;
    @Mock RedfishPowerService powerService;
    @InjectMocks GuestPowerControlService service;

    private void serverWith(RedfishTarget target, String powerBlockReason) {
        GuestServerDetailResponse server = mock(GuestServerDetailResponse.class);
        org.mockito.Mockito.lenient().when(server.redfishTarget()).thenReturn(target);
        org.mockito.Mockito.lenient().when(server.powerBlockReason()).thenReturn(powerBlockReason);
        given(queryService.findDetail(ID)).willReturn(server);
    }

    /** 신원이 맞지 않은 결과와 화면에 닿아야 할 사유. */
    static Stream<Arguments> refusals() {
        return Stream.of(
                Arguments.of("다른 장비가 답함", IdentityCheck.mismatched(),
                        "응답한 장비의 보드 시리얼이 이 서버와 다릅니다."),
                Arguments.of("연결 실패", IdentityCheck.unreachable(IdentityFailure.NOT_CONNECTED,
                                RedfishError.CONNECT_FAILED.getUserMessage()),
                        "BMC 에 연결하지 못했습니다. 주소, 네트워크, BMC 상태를 확인해야 합니다."),
                Arguments.of("자격 거부", IdentityCheck.unreachable(IdentityFailure.RESPONDED_WITHOUT_IDENTITY,
                                RedfishError.AUTH_FAILED.getUserMessage()),
                        "모든 자격증명이 거부됐습니다. 표준 비밀번호와 보드 시리얼(공장 기본 비밀번호)을 확인해야 합니다."),
                Arguments.of("시리얼이 빈 응답이거나 그 읽기만의 오류",
                        IdentityCheck.unreachable(IdentityFailure.RESPONDED_WITHOUT_IDENTITY),
                        "BMC 가 응답했지만 신원을 확인하지 못했습니다."),
                Arguments.of("기대 시리얼 없음", IdentityCheck.unreachable(IdentityFailure.NO_EXPECTED_SERIAL),
                        "보드 시리얼이 없어 BMC 신원을 확인할 수 없습니다."),
                Arguments.of("까닭을 받지 못한 연결 실패", IdentityCheck.unreachable(IdentityFailure.NOT_CONNECTED),
                        "BMC 에 연결하지 못했습니다. 주소, 네트워크, BMC 상태를 확인해야 합니다."));
    }

    @Test
    @DisplayName("reset: 신원이 맞으면 그 대상과 종류로 명령이 나가고 결과를 그대로 돌려준다")
    void reset_matched_sendsCommand() {
        serverWith(TARGET, null);
        given(provider.checkIdentity(TARGET, SERIAL)).willReturn(IdentityCheck.matched());
        PowerControlResult sent = PowerControlResult.sent(RedfishPowerState.OFF, "강제 끄기 명령을 보냈습니다.");
        given(powerService.reset(TARGET, RedfishResetType.FORCE_OFF)).willReturn(sent);

        assertThat(service.reset(ID, RedfishResetType.FORCE_OFF)).isSameAs(sent);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(provider, powerService);
        order.verify(provider).checkIdentity(TARGET, SERIAL);
        order.verify(powerService).reset(TARGET, RedfishResetType.FORCE_OFF);
    }

    @ParameterizedTest(name = "reset: {0} 이면 명령이 나가지 않고 사유가 실패 결과에 실린다")
    @MethodSource("refusals")
    void reset_notMatched_sendsNothing(String label, IdentityCheck check, String reason) {
        serverWith(TARGET, null);
        given(provider.checkIdentity(TARGET, SERIAL)).willReturn(check);

        PowerControlResult result = service.reset(ID, RedfishResetType.FORCE_RESTART);

        assertThat(result.kind()).isEqualTo(PowerControlResult.Kind.FAILED);
        assertThat(result.powerState()).isNull();
        assertThat(result.message()).isEqualTo(reason);
        verifyNoInteractions(powerService);
    }

    @ParameterizedTest(name = "powerOnOrRestart: {0} 이면 명령이 나가지 않는다")
    @MethodSource("refusals")
    void powerOnOrRestart_notMatched_sendsNothing(String label, IdentityCheck check, String reason) {
        serverWith(TARGET, null);
        given(provider.checkIdentity(TARGET, SERIAL)).willReturn(check);

        PowerControlResult result = service.powerOnOrRestart(ID);

        assertThat(result.kind()).isEqualTo(PowerControlResult.Kind.FAILED);
        assertThat(result.message()).isEqualTo(reason);
        verifyNoInteractions(powerService);
    }

    @Test
    @DisplayName("powerOnOrRestart: 신원이 맞으면 켜기 또는 재시작이 나간다")
    void powerOnOrRestart_matched_sendsCommand() {
        serverWith(TARGET, null);
        given(provider.checkIdentity(TARGET, SERIAL)).willReturn(IdentityCheck.matched());
        PowerControlResult sent = PowerControlResult.sent(RedfishPowerState.ON, "재시작 발행");
        given(powerService.powerOnOrRestart(TARGET)).willReturn(sent);

        assertThat(service.powerOnOrRestart(ID)).isSameAs(sent);
    }

    @Test
    @DisplayName("powerOnOrRestart: 전원 구획의 차단 사유는 보지 않는다(재시도 쪽 가드가 따로 막는다)")
    void powerOnOrRestart_ignoresPowerBlockReason() {
        serverWith(TARGET, "BIOS 자료를 수집하는 중에는 전원을 조작할 수 없습니다.");
        given(provider.checkIdentity(TARGET, SERIAL)).willReturn(IdentityCheck.matched());
        given(powerService.powerOnOrRestart(TARGET)).willReturn(PowerControlResult.sent(RedfishPowerState.ON, "켜기"));

        assertThat(service.powerOnOrRestart(ID).kind()).isEqualTo(PowerControlResult.Kind.SENT);
    }

    @Test
    @DisplayName("reset: 차단 사유가 있으면 신원 확인도 명령도 없이 그 사유로 거절한다")
    void reset_blocked_rejectsBeforeIdentity() {
        serverWith(TARGET, "회수된 서버는 전원을 조작할 수 없습니다.");

        assertThatThrownBy(() -> service.reset(ID, RedfishResetType.ON))
                .isInstanceOf(DisruptiveActionRejectedException.class)
                .hasMessageContaining("회수된 서버는 전원을 조작할 수 없습니다.");
        verifyNoInteractions(provider, powerService);
    }

    @Test
    @DisplayName("reset: BMC 가 없는 서버는 신원 확인 없이 지원 안 함으로 답한다")
    void reset_bmcMissing_unsupportedWithoutIdentity() {
        serverWith(new RedfishTarget(null, null), null);

        assertThat(service.reset(ID, RedfishResetType.ON).kind()).isEqualTo(PowerControlResult.Kind.UNSUPPORTED);
        verifyNoInteractions(provider, powerService);
    }

    @Test
    @DisplayName("powerOnOrRestart: BMC 가 없는 서버는 신원 확인 없이 지원 안 함으로 답한다")
    void powerOnOrRestart_bmcMissing_unsupportedWithoutIdentity() {
        serverWith(new RedfishTarget(null, null), null);

        assertThat(service.powerOnOrRestart(ID).kind()).isEqualTo(PowerControlResult.Kind.UNSUPPORTED);
        verifyNoInteractions(provider, powerService);
    }

    @Test
    @DisplayName("보드 시리얼이 없는 서버: 없는 시리얼을 그대로 대조에 넘기고, 돌아온 사유로 답하며 명령을 보내지 않는다")
    void noBoardSerial_passesNullSerialAndSendsNothing() {
        RedfishTarget noSerial = new RedfishTarget("192.0.2.10", null);
        serverWith(noSerial, null);
        given(provider.checkIdentity(noSerial, null))
                .willReturn(IdentityCheck.unreachable(IdentityFailure.NO_EXPECTED_SERIAL));

        PowerControlResult result = service.powerOnOrRestart(ID);

        assertThat(result.kind()).isEqualTo(PowerControlResult.Kind.FAILED);
        assertThat(result.message()).isEqualTo("보드 시리얼이 없어 BMC 신원을 확인할 수 없습니다.");
        verifyNoInteractions(powerService);
    }

    @Test
    @DisplayName("state: 신원이 맞으면 대조 뒤에 전원 상태를 읽는다")
    void state_matched_readsAfterIdentity() {
        serverWith(TARGET, null);
        given(provider.checkIdentity(TARGET, SERIAL)).willReturn(IdentityCheck.matched());
        PowerControlResult state = PowerControlResult.sent(RedfishPowerState.ON, "현재 전원 상태: 켜짐");
        given(powerService.powerState(TARGET)).willReturn(state);

        assertThat(service.state(ID)).isSameAs(state);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(provider, powerService);
        order.verify(provider).checkIdentity(TARGET, SERIAL);
        order.verify(powerService).powerState(TARGET);
    }

    @ParameterizedTest(name = "state: {0} 이면 전원 상태를 읽지 않고 사유로 답한다")
    @MethodSource("refusals")
    void state_notMatched_readsNothing(String label, IdentityCheck check, String reason) {
        serverWith(TARGET, null);
        given(provider.checkIdentity(TARGET, SERIAL)).willReturn(check);

        PowerControlResult result = service.state(ID);

        assertThat(result.kind()).isEqualTo(PowerControlResult.Kind.FAILED);
        assertThat(result.powerState()).isNull();
        assertThat(result.message()).isEqualTo(reason);
        verifyNoInteractions(powerService);
    }

    @Test
    @DisplayName("state: 전원 구획의 차단 사유가 있어도 조회는 된다(회수됨, 굽는 중에도 상태는 본다)")
    void state_ignoresPowerBlockReason() {
        serverWith(TARGET, "회수된 서버는 전원을 조작할 수 없습니다.");
        given(provider.checkIdentity(TARGET, SERIAL)).willReturn(IdentityCheck.matched());
        given(powerService.powerState(TARGET)).willReturn(PowerControlResult.sent(RedfishPowerState.OFF, "현재 전원 상태: 꺼짐"));

        assertThat(service.state(ID).kind()).isEqualTo(PowerControlResult.Kind.SENT);
    }

    @Test
    @DisplayName("state: BMC 가 없는 서버는 신원 확인 없이 지원 안 함으로 답한다")
    void state_bmcMissing_unsupportedWithoutIdentity() {
        serverWith(new RedfishTarget(null, null), null);

        assertThat(service.state(ID).kind()).isEqualTo(PowerControlResult.Kind.UNSUPPORTED);
        verifyNoInteractions(provider, powerService);
    }

    @Test
    @DisplayName("없는 서버: 조회의 예외가 그대로 올라간다")
    void unknownServer_propagates() {
        given(queryService.findDetail(ID)).willThrow(new GuestServerNotFoundException(ID));

        assertThatThrownBy(() -> service.reset(ID, RedfishResetType.ON)).isInstanceOf(GuestServerNotFoundException.class);
        assertThatThrownBy(() -> service.powerOnOrRestart(ID)).isInstanceOf(GuestServerNotFoundException.class);
        assertThatThrownBy(() -> service.state(ID)).isInstanceOf(GuestServerNotFoundException.class);
        verifyNoInteractions(provider, powerService);
    }
}
