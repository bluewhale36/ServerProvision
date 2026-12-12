package com.example.serverprovision.execution.engine.setting.step;

import com.example.serverprovision.execution.engine.setting.SettingAxis;
import com.example.serverprovision.execution.engine.setting.SettingLedger;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 4행 — 감지 보드의 템플릿 가운데 실제로 구운 BIOS 펌웨어를 선언한 것이 없거나 둘 이상이다(U10). 굽기 직전 판정이 이미 막으므로
 * 굽고 나서 템플릿의 호환을 바꾼 경우에만 온다. 다른 버전용 템플릿 값을 섞어 보내면 엉뚱한 속성을 건드리므로 건너뛰지 않고 실패한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FailUndecidedTemplateStep implements SettingStep {

    private final SettingLedger ledger;

    @Override
    public int order() {
        return 4;
    }

    @Override
    public boolean matches(SettingContext context) {
        return context.axis() == SettingAxis.BIOS && context.target() != null && context.target().isBlocked();
    }

    @Override
    public void execute(SettingContext context) {
        ledger.failAtCursor(context.server(), context.progress(), SettingLedger.TEMPLATE_UNDECIDED,
                context.target().blockReason(), context.now());
        log.warn("[setting] {} — 적용할 BIOS 세팅 템플릿을 정할 수 없어 실패 전환", context.server().getId());
    }
}
