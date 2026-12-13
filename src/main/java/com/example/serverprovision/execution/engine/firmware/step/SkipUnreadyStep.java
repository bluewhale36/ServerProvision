package com.example.serverprovision.execution.engine.firmware.step;

import com.example.serverprovision.execution.engine.boot.PhaseEntryGate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 3행. 착수 전인데 재료나 수단이 갖춰지지 않았거나 결손 대기 중인 게스트를 받는다. 이 행이 받지 않으면
 * 아래의 굽기 행이 전원을 끄지 않은 채 굽기 시작한다.
 *
 * <p>준비도를 착수 전에만 본다. 착수한 뒤에도 보면 집행 도중 자원이 무너졌을 때 굽는 중인 Task 를 놓친다.
 * 굽기 수단이 없는 게스트(BMC 주소 없음)도 여기서 걸린다. 굽고 나서 확인하지 못하는 상태가 최악이라 굽기 전에 막는다.</p>
 *
 * <p>결손 사다리(대기 진입, 해제, 시한 만료의 실패 전환)를 이 행이 집행한다. 굽기는 서버가 어떤 상태든 BMC 로 하므로
 * 대기의 판정도 서버의 네트워크 부팅을 기다리지 않는다. 서버의 부팅 요청도 같은 사다리를 집행한다.</p>
 */
@Component
@RequiredArgsConstructor
public class SkipUnreadyStep implements FlashStep {

    private final PhaseEntryGate entryGate;

    @Override
    public int order() {
        return 3;
    }

    @Override
    public boolean matches(FlashContext context) {
        return context.holding() || context.blockedBeforeStart();
    }

    @Override
    public void execute(FlashContext context) {
        // 착수하지 않는다. 대기로 들이거나, 재료가 돌아왔으면 풀거나, 시한이 지났으면 실패로 닫는다.
        // 굽기 수단이나 굽기 계획이 없는 서버는 게이트가 준비됨으로 보아 아무것도 바뀌지 않는다.
        entryGate.evaluate(context.server(), context.progress(), context.now());
    }
}
