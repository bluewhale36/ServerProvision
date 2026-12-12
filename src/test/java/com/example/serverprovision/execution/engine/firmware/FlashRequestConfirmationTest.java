package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.service.FirmwareImageTokenRegistry;
import com.example.serverprovision.global.redfish.RedfishTarget;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 결과를 모르는 굽기 요청의 판정. 굽기를 시작하지 않았다고 닫는 것은 세 조건이 모두 참일 때뿐이고,
 * 하나라도 확인되지 않으면 기다린다. 틀릴 때 잠그는 쪽으로 틀리는지를 고정한다.
 */
class FlashRequestConfirmationTest {

    private static final LocalDateTime STARTED = LocalDateTime.of(2026, 12, 10, 21, 0);
    private static final Duration FLASH_LIMIT = Duration.ofMinutes(15);
    /** 접수 확인 창은 기본 3 분이다. */
    private static final LocalDateTime IN_WINDOW = STARTED.plusMinutes(2);
    private static final LocalDateTime AFTER_WINDOW = STARTED.plusMinutes(4);
    private static final LocalDateTime AFTER_LIMIT = STARTED.plusMinutes(16);
    private static final RedfishTarget TARGET = new RedfishTarget("10.10.0.51", "BOARD-SERIAL");
    private static final UUID SERVER = UUID.randomUUID();

    private final FirmwareImageTokenRegistry tokenRegistry = mock(FirmwareImageTokenRegistry.class);
    private final FirmwareUpdateProvider provider = mock(FirmwareUpdateProvider.class);
    private final FlashRequestConfirmation confirmation =
            new FlashRequestConfirmation(new FlashTimeoutPolicy(new MockEnvironment()), tokenRegistry);

    @Test
    @DisplayName("굽기 시한이 지났으면 결과 불명이다. BMC 를 더 조회하지 않는다")
    void afterTheFlashLimitIsUnsettled() {
        assertThat(judge(provider, AFTER_LIMIT)).containsExactly("unsettled");

        verify(provider, never()).findActiveFlashTask(any());
    }

    @Test
    @DisplayName("진행 중인 갱신 Task 를 찾으면 접수 확인 창 안이든 뒤든 그 경로로 이어 읽는다. 토큰은 거두지 않는다")
    void activeTaskResumes() {
        given(provider.findActiveFlashTask(TARGET)).willReturn(FlashTaskLookup.found("/redfish/v1/TaskService/Tasks/7"));

        assertThat(judge(provider, IN_WINDOW)).containsExactly("resume:/redfish/v1/TaskService/Tasks/7");
        assertThat(judge(provider, AFTER_WINDOW)).containsExactly("resume:/redfish/v1/TaskService/Tasks/7");
        verify(tokenRegistry, never()).revokeIfNeverPulled(any(), any());
    }

    @Test
    @DisplayName("창이 지났고 진행 중인 Task 가 없고 이미지를 당겨 간 적이 없으면 굽기를 시작하지 않은 것이다. 토큰은 그 확인과 함께 거둔다")
    void allThreeConditionsCloseAsNotStarted() {
        given(provider.findActiveFlashTask(TARGET)).willReturn(FlashTaskLookup.noneActive());
        given(tokenRegistry.revokeIfNeverPulled(SERVER, FirmwareAxis.BIOS)).willReturn(true);

        assertThat(judge(provider, AFTER_WINDOW)).containsExactly("notStarted");
    }

    @Test
    @DisplayName("진행 중인 Task 가 없어도 접수 확인 창 안이면 기다린다. BMC 가 늦게 당겨 갈 수 있으므로 토큰도 거두지 않는다")
    void withinTheWindowWaits() {
        given(provider.findActiveFlashTask(TARGET)).willReturn(FlashTaskLookup.noneActive());
        given(tokenRegistry.revokeIfNeverPulled(SERVER, FirmwareAxis.BIOS)).willReturn(true);

        assertThat(judge(provider, IN_WINDOW)).containsExactly("wait");
        verify(tokenRegistry, never()).revokeIfNeverPulled(any(), any());
    }

    @Test
    @DisplayName("BMC 가 이미지를 당겨 갔거나 토큰의 기억이 없으면 진행 중인 Task 가 없어도 기다린다. 이미 다 구웠을 수 있다")
    void pulledOrForgottenTokenWaits() {
        given(provider.findActiveFlashTask(TARGET)).willReturn(FlashTaskLookup.noneActive());
        given(tokenRegistry.revokeIfNeverPulled(SERVER, FirmwareAxis.BIOS)).willReturn(false);

        assertThat(judge(provider, AFTER_WINDOW)).containsExactly("wait");
    }

    @Test
    @DisplayName("조회가 판정 불가면 창이 지났어도 기다린다. 토큰을 거두지 않는다")
    void undeterminedLookupWaits() {
        given(provider.findActiveFlashTask(TARGET)).willReturn(FlashTaskLookup.undetermined());
        given(tokenRegistry.revokeIfNeverPulled(SERVER, FirmwareAxis.BIOS)).willReturn(true);

        assertThat(judge(provider, AFTER_WINDOW)).containsExactly("wait");
        verify(tokenRegistry, never()).revokeIfNeverPulled(any(), any());
    }

    @Test
    @DisplayName("굽기 제공자가 없으면 물어볼 곳이 없어 판정 불가로 본다")
    void withoutProviderWaits() {
        given(tokenRegistry.revokeIfNeverPulled(SERVER, FirmwareAxis.BIOS)).willReturn(true);

        assertThat(judge(null, AFTER_WINDOW)).containsExactly("wait");
        verify(tokenRegistry, never()).revokeIfNeverPulled(any(), any());
    }

    @Test
    @DisplayName("결과를 모르는 요청을 글자로 찍어도 대상의 보드 시리얼이 나가지 않는다")
    void requestDoesNotPrintTheBoardSerial() {
        assertThat(request(provider, IN_WINDOW).toString()).contains(SERVER.toString()).doesNotContain("BOARD-SERIAL");
    }

    private FlashRequestInDoubt request(FirmwareUpdateProvider flashProvider, LocalDateTime now) {
        return new FlashRequestInDoubt(flashProvider, TARGET, SERVER, FirmwareAxis.BIOS, STARTED, FLASH_LIMIT, now);
    }

    /** 판정을 한 번 받아 불린 것을 적는다. 넷 가운데 하나만 불려야 한다. */
    private List<String> judge(FirmwareUpdateProvider flashProvider, LocalDateTime now) {
        List<String> called = new ArrayList<>();
        confirmation.judge(request(flashProvider, now), new FlashRequestVerdict() {
            @Override public void resumeWith(String taskPath) { called.add("resume:" + taskPath); }
            @Override public void notStarted() { called.add("notStarted"); }
            @Override public void unsettled() { called.add("unsettled"); }
            @Override public void keepWaiting() { called.add("wait"); }
        });
        return called;
    }
}
