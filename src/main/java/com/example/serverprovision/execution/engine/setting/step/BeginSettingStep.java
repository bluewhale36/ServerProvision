package com.example.serverprovision.execution.engine.setting.step;

import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.IdentityCheck;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import com.example.serverprovision.execution.engine.setting.SettingAxis;
import com.example.serverprovision.execution.engine.setting.BiosRegistryCheckPort;
import com.example.serverprovision.execution.engine.setting.RegistryCheck;
import com.example.serverprovision.execution.engine.setting.SettingLedger;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishBiosService;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishPowerState;
import com.example.serverprovision.global.redfish.RedfishRequestException;
import com.example.serverprovision.global.redfish.RedfishResetType;
import com.example.serverprovision.global.redfish.RedfishTarget;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

/**
 * 7행 — BIOS 착수(E3-1 D-4): ① 신원 대조 → ② 원장 열기(되돌리기 어려운 조작보다 먼저) → ③ 목표 전체를 PATCH
 * (현재값과 같아도 다시 쓴다 — 생략 판단 없음) → ④ pending 관찰(실패 판정 아님) → ⑤ 재부팅 → rebootAt.
 * 열린 행이 rebootAt 없이 남아 있으면(직전 주기가 재부팅 뒤에 죽음) 그 행을 이어 ①③④⑤ 를 다시 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BeginSettingStep implements SettingStep {

    private final SettingLedger ledger;
    private final BmcIdentityProbe identityProbe;
    private final RedfishBiosService biosService;
    private final RedfishPowerService powerService;
    private final FlashTimeoutPolicy timeoutPolicy;
    private final BiosRegistryCheckPort registryPort;
    private final SettingFailure failure;
    private final Clock clock;

    @Override
    public int order() {
        return 7;
    }

    @Override
    public boolean matches(SettingContext context) {
        return context.axis() == SettingAxis.BIOS && context.target() != null && !context.target().isEmpty()
                && context.bmcDetected();
    }

    @Override
    public void execute(SettingContext context) {
        Optional<ProvisioningHistory> resumed = context.runningRow();
        RedfishTarget target = context.redfishTarget();

        BmcIdentity identity = identityProbe.probe(context.provider(), target,
                context.detail().getBoardSerial(), context.detail(), "setting");
        if (identity == BmcIdentity.MISMATCHED) {
            failure.fail(context, resumed, SettingLedger.IDENTITY_MISMATCH, IdentityCheck.MISMATCH_DETAIL);
            return;
        }
        if (identity == BmcIdentity.UNREACHABLE) {
            if (timeoutPolicy.isExpired(context.attemptSince(), timeoutPolicy.returnLimit(), context.now())) {
                failure.fail(context, resumed, SettingLedger.BMC_UNREACHABLE, identityProbe.unreachableDetail(context.detail()));
                return;
            }
            // 침묵 대기의 흔적(E2-4 R6) — 원장 행 없이 기다리는 구간이 로그에도 안 남아 20분이 통째로 어두웠다.
            log.debug("[setting] {} — BMC 신원 확인 대기(응답 없음) — 복귀 시한까지 다음 주기 재시도",
                    context.server().getId());
            return;
        }

        ProvisioningHistory row = resumed.orElseGet(() -> ledger.open(context.server(), context.target(), context.now()));
        Map<String, Object> attributes = context.target().attributes();
        // BMC 에서 지금의 속성 JSON 을 받아 먼저 대조한다. 어긋나면 값을 보내지 않고 닫는다. 받지 못한 것은
        // 판정이 없는 것이지 맞는 것이 아니므로 값을 그대로 보내 BMC 의 400 에 맡긴다.
        RegistryCheck check = registryPort.check(context.server().getId(), target, attributes);
        if (check.hasViolations()) {
            failure.close(context, row, SettingLedger.VALUE_NOT_IN_REGISTRY, check.mismatchDetail());   // PATCH 없이 닫는다
            return;
        }
        try {
            biosService.patchPending(target, attributes);
        } catch (RedfishRequestException e) {
            failure.close(context, row, SettingLedger.PATCH_REJECTED, e.getMessage());
            return;
        }
        boolean pendingSeen = biosService.pending(target)
                .map(pending -> covers(pending.path("Attributes"), attributes))
                .orElse(false);
        ledger.markPending(row, pendingSeen);

        RedfishResetType reset = powerService.powerState(target).powerState() == RedfishPowerState.OFF
                ? RedfishResetType.ON : RedfishResetType.FORCE_RESTART;
        // HF24 — 다음 부팅을 무장하지 않는다. 설정 적용의 내부 재시작까지 끝나면 공장 부트 순서대로 네트워크로 돌아온다.
        PowerControlResult result = powerService.reset(target, reset);
        if (result.kind() == PowerControlResult.Kind.FAILED) {
            log.info("[setting] {} — 재부팅 명령 실패, 다음 주기 재시도 : {}", context.server().getId(), result.message());
            return;   // 행은 rebootAt 없이 남는다 — 다음 주기가 이 행을 이어 다시 한다
        }
        // HF25 — 주기 시작 시각이 아니라 재시작 명령이 성공한 뒤의 시각을 적는다. 그 전에 iPXE 대기 루프가 보낸 /boot 가
        // 재부팅 복귀로 읽히던 것(10~11 월 READBACK_MISMATCH 7 건, 36~48 초 만의 가짜 복귀)을 막는다.
        ledger.markRebooted(row, LocalDateTime.now(clock));
        log.info("[setting] {} — BIOS 설정 {}개 PATCH(pending {}), {} 발행 : {}", context.server().getId(),
                attributes.size(), pendingSeen ? "확인" : "미확인", reset.name(), result.message());
    }

    private static boolean covers(JsonNode pending, Map<String, Object> attributes) {
        return attributes.entrySet().stream().allMatch(e -> ReadbackValues.same(pending.get(e.getKey()), e.getValue()));
    }
}
