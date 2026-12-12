package com.example.serverprovision.execution.engine.firmware;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 굽기 요청 하나의 결과. 접수, 거절, 미수신 셋이다.
 * 미수신은 요청이 BMC 에 닿았는지 알 수 없는 경우다. BMC 가 굽는 중일 수 있으므로 거절과 같게 닫지 않는다.
 * 결과가 정산을 스스로 부른다. 보내는 쪽에 결과마다의 분기를 두지 않기 위해서다.
 */
public sealed interface FlashRequestOutcome {

    /** 이 결과를 그 굽기 시작 기록에 적게 한다. 미수신은 아무것도 적지 않아 기록이 작업 경로 없이 열린 채 남는다. */
    <E> void settle(FlashRequestSettler<E> settler, E recorded, LocalDateTime now);

    /** 2xx 응답에서 읽은 작업 경로로 결과를 만든다. 경로가 없으면 굽기가 접수됐는지 확인할 수 없어 미수신이다. */
    static FlashRequestOutcome ofTaskPath(Optional<String> taskPath) {
        return taskPath.filter(path -> !path.isBlank())
                .<FlashRequestOutcome>map(Accepted::new)
                .orElseGet(Unanswered::new);
    }

    /** BMC 가 요청을 받아 작업 경로를 주었다. */
    record Accepted(String taskPath) implements FlashRequestOutcome {

        @Override
        public <E> void settle(FlashRequestSettler<E> settler, E recorded, LocalDateTime now) {
            settler.accepted(recorded, taskPath);
        }
    }

    /** BMC 가 4xx 로 답했거나 요청을 보내지 못했다. 굽기는 시작되지 않았다. */
    record Refused() implements FlashRequestOutcome {

        @Override
        public <E> void settle(FlashRequestSettler<E> settler, E recorded, LocalDateTime now) {
            settler.rejected(recorded, now);
        }
    }

    /** 응답을 받지 못했거나 응답에 작업 경로가 없다. 진행을 읽는 단계가 BMC 의 갱신 Task 를 조회해 판정한다. */
    record Unanswered() implements FlashRequestOutcome {

        @Override
        public <E> void settle(FlashRequestSettler<E> settler, E recorded, LocalDateTime now) {
            // 적지 않는다. 내준 이미지 토큰도 거두지 않는다. BMC 가 이미지를 당겨 가는 중일 수 있다.
        }
    }
}
