package com.example.serverprovision.execution.engine.setting.step;

import com.example.serverprovision.execution.engine.setting.BiosSettingTarget;
import com.example.serverprovision.execution.engine.setting.SettingAxis;
import com.example.serverprovision.execution.engine.setting.SettingLedger;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

class FailUndecidedTemplateStepTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 12, 23, 0);
    private static final String REASON = "구운 BIOS 펌웨어를 알 수 없어 적용할 BIOS 세팅 템플릿을 정할 수 없습니다.";

    private final SettingLedger ledger = Mockito.mock(SettingLedger.class);
    private final FailUndecidedTemplateStep step = new FailUndecidedTemplateStep(ledger);

    private static SettingContext context(SettingAxis axis, BiosSettingTarget target) {
        SettingContext context = Mockito.mock(SettingContext.class);
        Mockito.lenient().when(context.axis()).thenReturn(axis);
        Mockito.lenient().when(context.target()).thenReturn(target);
        return context;
    }

    @Test
    @DisplayName("템플릿을 정할 수 없는 BIOS 목표에만 걸린다. 값이 있는 목표, 목표 없음, BMC 구간에는 걸리지 않는다")
    void matchesOnlyBlockedBiosTarget() {
        assertThat(step.matches(context(SettingAxis.BIOS, BiosSettingTarget.blocked(REASON)))).isTrue();
        assertThat(step.matches(context(SettingAxis.BIOS, new BiosSettingTarget(Map.of("TER012", "ANSI"))))).isFalse();
        assertThat(step.matches(context(SettingAxis.BIOS, null))).isFalse();
        assertThat(step.matches(context(SettingAxis.BMC, BiosSettingTarget.blocked(REASON)))).isFalse();
    }

    @Test
    @DisplayName("원장에 '템플릿을 정할 수 없음' 사유와 까닭 문장을 남기고 실패로 바꾼다")
    void recordsReasonAndFails() {
        GuestServer server = Mockito.mock(GuestServer.class);
        given(server.getId()).willReturn(UUID.randomUUID());
        ProvisioningProgress progress = Mockito.mock(ProvisioningProgress.class);
        SettingContext context = context(SettingAxis.BIOS, BiosSettingTarget.blocked(REASON));
        given(context.server()).willReturn(server);
        given(context.progress()).willReturn(progress);
        given(context.now()).willReturn(NOW);

        step.execute(context);

        then(ledger).should().failAtCursor(server, progress, SettingLedger.TEMPLATE_UNDECIDED, REASON, NOW);
    }
}
