package com.example.serverprovision.execution.engine.firmware.step;

import com.example.serverprovision.execution.engine.firmware.BmcIdentityGuard;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashEvent;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.firmware.InstalledFirmwareRecorder;
import com.example.serverprovision.execution.engine.phase.PhaseCursorAdvancer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 8행 — 게스트가 돌아왔다. 축마다 반영을 확인하고 종결한다(E2-2 §5).
 *
 * <p>게스트의 재진입이 곧 <b>POST 를 지났다</b>는 신호다 — BIOS 는 재부팅해야 새 버전을 보고하므로
 * 그 신호를 기다려야 한다.</p>
 *
 * <p>이 읽기는 <b>종결 판정의 근거</b>이므로 신원을 먼저 확인한다(D-11). 잘못된 대상의 버전이 우연히
 * 목표와 같으면 phase 를 성공으로 닫고 커서를 전진시키는데, 그러면 굽지 않았거나 남의 장비를 굽고서
 * "문제없이 지났다" 고 원장에 남는다.</p>
 *
 * <p>반영이 어긋나면 그 축에 <b>두 번째 행</b>을 남긴다 — 앞 행을 고쳐 쓰면 "전송은 완료됐다" 는 사실이
 * 사라지고, 원장은 append-only 다(DEC-3).</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VerifyFlashStep implements FlashStep {

    private final BmcIdentityGuard identityGuard;
    private final PhaseCursorAdvancer phaseCursorAdvancer;
    private final FlashLedger ledger;
    private final InstalledFirmwareRecorder installedFirmware;

    static final String NOTHING_TO_VERIFY = "구운 펌웨어가 없어 확인할 것이 없습니다.";

    @Override
    public int order() {
        return 8;
    }

    @Override
    public boolean matches(FlashContext context) {
        return context.nextUntouchedAxis().isEmpty() && context.guestReturned();
    }

    @Override
    public void execute(FlashContext context) {
        if (!identityGuard.confirm(context, FirmwareAxis.of(context.progress().getCurrentStep()))) {
            return;
        }
        List<String> confirmed = new ArrayList<>();
        Map<FirmwareAxis, String> readVersions = new EnumMap<>(FirmwareAxis.class);
        for (FirmwareAxis axis : FirmwareAxis.values()) {
            String expected = expectedVersionOf(context, axis);
            if (expected == null) {
                continue;   // 굽지 않은 축은 대조할 것이 없다.
            }
            Optional<String> actual = context.provider().readVersion(context.target(), axis);
            if (actual.isEmpty() || !FlashAxisStep.sameVersion(actual.get(), expected)) {
                context.progress().positionAt(axis.getStep(), context.now());
                ledger.failAxis(context.server(), context.progress(), axis, FlashLedger.VERIFY_MISMATCH,
                        "구운 뒤 다시 읽은 버전이 목표와 다릅니다(목표 " + expected + ", 읽은 값 " + actual.orElse("읽지 못함") + ").", context.now());
                return;
            }
            confirmed.add(axis.label() + " " + expected);
            readVersions.put(axis, actual.get());
        }
        // 모든 축이 맞았을 때만 적는다. 어긋나 실패로 닫힌 시도는 서버 정보를 바꾸지 않는다(HF66).
        installedFirmware.record(context.server(), readVersions);
        log.info("[flash] {} — 반영 확인 완료", context.server().getId());
        // 이 줄이 단계의 끝 시각이 된다. 커서를 다음 단계로 옮기기 전에 이 단계의 자리에 적는다.
        ledger.event(context.server(), context.progress(), FlashEvent.VERIFIED, verifiedDetail(confirmed), context.now());
        // 전진 · 종단 판정은 진단 완주와 같은 지점을 쓴다 — 소유 phase 를 읽어 다음으로 가거나 종단한다(ES-1).
        phaseCursorAdvancer.advanceOrComplete(context.progress(), context.server().getId(), context.now());
    }

    /** 반영 확인 줄의 문장. 확인한 값을 싣는다. 구운 것이 없으면 대조할 것이 없었다고 적는다. */
    static String verifiedDetail(List<String> confirmed) {
        return confirmed.isEmpty() ? NOTHING_TO_VERIFY
                : "읽은 버전이 목표 버전과 같습니다(" + String.join(", ", confirmed) + ").";
    }

    /** 그 축에 무엇을 구우라고 적었는가 — 확인 기준은 지금 판정이 아니라 <b>원장의 기록</b>이다(D-4). */
    private static String expectedVersionOf(FlashContext context, FirmwareAxis axis) {
        return context.flashRowOf(axis).map(ProvisioningHistory::flashTargetVersion).orElse(null);
    }
}
