package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.boot.IpxeScripts;
import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.engine.phase.ProvisioningPhaseExecutor;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningMotion;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 펌웨어 갱신 phase 실행기(E2-1-b) — 이 슬라이스에서는 <b>무엇을 어느 버전으로 구울지 정하는 데까지</b>가
 * 책임이다. 실제 flash 는 E2-2(BIOS) · E2-3(BMC) 가 이 골격 위에 얹는다.
 *
 * <p>빈으로 등록되는 순간 dispatch 매트릭스의 "미구현 phase HOLD" 행이 이 실행기 위임으로 바뀐다 —
 * 신규 phase 지원이 분기 추가가 아니라 빈 등록이라는 SPI 계약(DEC-6)의 두 번째 실물이다.</p>
 *
 * <p>이 단계의 진입, 자원 대기(진입과 해제), 재시도는 세부 단계 내역에 한 줄씩 남긴다. 굽기 워커가 쓰는 원장과 같은 자리다.</p>
 */
@Component
@RequiredArgsConstructor
public class FirmwareUpdatingExecutor implements ProvisioningPhaseExecutor {

    private final FirmwareResolutionProvider firmwareResolutionProvider;
    private final FlashLedger flashLedger;

    /** 대기 진입 줄을 쓰는 순간 막힌 쪽이 없을 때의 문장. 판정과 기록 사이에 자원이 돌아온 경우다. */
    static final String SHORTAGE_UNKNOWN = "자원이 갖춰지지 않아 기다립니다.";
    static final String HOLD_RELEASED_DETAIL = "자원이 갖춰져 다시 진행합니다.";
    static final String RETRIED_DETAIL = "운영자가 재시도했습니다.";
    /** 사유를 비우면 화면이 사유 코드를 대신 보인다. 그래서 단계 머리의 시작 시각과 낱말이 맞는 문장을 적는다. */
    static final String ENTERED_DETAIL = "단계를 시작했습니다.";

    @Override
    public ProvisioningPhase phase() {
        return ProvisioningPhase.FIRMWARE_UPDATING;
    }

    /**
     * 진입 준비도 — 해석을 부수효과 없이 한 번 돌려 본 결과가 곧 판정이다(E2-1-b D-1). 별도의 검증
     * 로직을 새로 짓지 않으므로 "화면이 경고한 것 = 실행이 거절한 것" 이 구조로 보장된다.
     * 활성 할당이 없거나 정의서에 펌웨어 갱신 단계가 없으면 판정 대상이 아니라 준비됨으로 본다.
     */
    @Override
    public PhaseReadiness readiness(GuestServer server, ProvisioningProgress progress) {
        return firmwareResolutionProvider.resolveFor(server.getId())
                .map(FirmwareResolution::toReadiness)
                .orElseGet(PhaseReadiness::ready);
    }

    /**
     * 단계에 들어온 시각을 세부 단계 내역의 첫 줄로 남긴다. 줄 없이 기다리다 실패하면 그 실패 줄이 첫 줄이 되어,
     * 재시도한 뒤 단계 머리가 앞 시도의 실패 시각을 시작으로 보였다.
     */
    @Override
    public void onEntered(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
        flashLedger.event(server, progress, FlashEvent.PHASE_ENTERED, ENTERED_DETAIL, now);
    }

    /** 무엇이 없어 기다리는지를 세부 단계 내역에 남긴다. 자원이 돌아온 뒤에도 그때의 까닭을 화면에서 되짚을 수 있다. */
    @Override
    public void onHoldEntered(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
        String shortage = firmwareResolutionProvider.resolveFor(server.getId())
                .map(FirmwareResolution::blockedCauses)
                .filter(causes -> !causes.isBlank())
                .orElse(SHORTAGE_UNKNOWN);
        flashLedger.event(server, progress, FlashEvent.HOLD_ENTERED, shortage, now);
    }

    @Override
    public void onHoldReleased(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
        flashLedger.event(server, progress, FlashEvent.HOLD_RELEASED, HOLD_RELEASED_DETAIL, now);
    }

    @Override
    public void onRetried(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
        flashLedger.event(server, progress, FlashEvent.RETRIED, RETRIED_DETAIL, now);
    }

    /**
     * 이 phase 에서 게스트가 하는 일은 <b>없다</b> — 굽는 것은 서버가 BMC 에게 시키고, 그동안 게스트는
     * 꺼져 있다(E2-2 D-3). 그래서 여기서 주는 것은 언제나 대기 스크립트이며, 어느 대기인지만 갈린다.
     *
     * <p>집행에 착수한 게스트({@code STEP_RUNNING})가 이 자리에 왔다는 것은 <b>전원이 다시 들어와
     * 돌아왔다</b>는 뜻이다 — 그 재진입이 곧 "POST 를 지났다" 는 신호이고, 서버는 그때부터 인벤토리를
     * 읽어 반영을 확인한다. 아직 착수 전이면 무엇을 구울지만 알려 주고 워커를 기다린다.</p>
     */
    @Override
    public String bootScript(GuestServer server, ProvisioningProgress progress, String reentryUrl) {
        if (progress.getMotion() == ProvisioningMotion.STEP_RUNNING) {
            return IpxeScripts.awaitingFirmwareVerification(reentryUrl);
        }
        String summary = firmwareResolutionProvider.resolveFor(server.getId())
                .map(FirmwareResolution::wireSummary)
                .orElse("no target");
        return IpxeScripts.awaitingFirmwareFlash(summary, reentryUrl);
    }
}
