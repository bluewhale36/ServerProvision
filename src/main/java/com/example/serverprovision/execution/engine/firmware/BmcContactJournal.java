package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.firmware.step.FlashContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 굽기 워커가 BMC 를 불러 본 결과를 남기는 자리. 기록판에는 매번 적고, 원장에는 연결이 끊긴 때와 돌아온 때에만 한 줄씩 적는다.
 * 원장에 쓸지는 기록판이 아니라 원장의 마지막 접촉 사건으로 정한다. 기록판은 메모리에만 있어 앱을 재기동하면 비고,
 * 그것으로 가르면 같은 단절이 한 번 더 적힌다.
 */
@Component
@RequiredArgsConstructor
public class BmcContactJournal {

    static final String LOST_DETAIL = "BMC 에 닿지 못해 다시 시도합니다.";
    /** BMC 는 펌웨어를 구운 뒤 스스로 재기동한다. 그 동안 닿지 않는 것은 예정된 일이다. BMC 가 굽기 요청을 받아들인 뒤에만 쓴다. */
    static final String REBOOTING_DETAIL = "BMC 를 구운 뒤 재기동하는 중이라 닿지 않습니다. 다시 시도합니다.";
    static final String RECOVERED_DETAIL = "BMC 에 다시 닿았습니다.";

    private final BmcContactBoard board;
    private final FlashLedger ledger;

    /** 이번 주기의 접촉 결과를 적는다. 전이 시각을 바꾸기 전에 부른다. 기록판이 접촉을 그 대기의 것으로 묶는다. */
    public void record(FlashContext context, BmcContactEffect effect) {
        context.recordContact(board, effect);
        String lostDetail = context.bmcRebootingAfterFlash(board.rebootGrace()) ? REBOOTING_DETAIL : LOST_DETAIL;
        effect.turn(context.contactLost(), lostDetail).ifPresent(turn -> write(context, turn));
    }

    /** 이 접촉을 끝으로 대기를 실패로 닫는 주기의 기록. 끊긴 것은 원장에 남기지 않고, 끊겼다가 닿은 것은 남긴다. */
    public void recordClosing(FlashContext context, BmcContactEffect effect) {
        context.recordContact(board, effect);
        effect.turnWhenClosing(context.contactLost()).ifPresent(turn -> write(context, turn));
    }

    private void write(FlashContext context, BmcContactEffect.ContactTurn turn) {
        ledger.event(context.server(), context.progress(), turn.event(), turn.detail(), context.now());
    }
}
