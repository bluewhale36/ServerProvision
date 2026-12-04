package com.example.serverprovision.execution.engine;

import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 워커가 한 서버를 연달아 처리하지 못한 사실을 든다. 처리하지 못한 주기는 통째로 되돌려져 DB 에 흔적이 없으므로
 * 메모리에 둔다. 화면이 이것을 읽어 운영자에게 알린다. 앱을 다시 띄우면 비고 다음 주기가 다시 채운다.
 *
 * <p>알릴 만큼 이어진 때와 풀린 때에 화면으로 신호를 보낸다. 실패한 주기에는 커밋이 없어 달리 신호가 나가지 않고,
 * 열어 둔 화면은 그 신호가 있어야 다시 그린다.</p>
 *
 * <p>실패는 진행의 마지막 전이 시각과 함께 적는다. 재시도처럼 워커 밖에서 전이가 일어나면 워커는 그 서버를
 * 끝까지 돌린 적이 없어 앞의 실패가 남는다. 그 실패를 이번 것으로 세지 않으려는 것이다.</p>
 */
@Component
@RequiredArgsConstructor
public class WorkerStallBoard {

    private static final int MAX_ENTRIES = 512;

    /** 알리기 시작하는 연속 실패 횟수. 한두 번은 운영자의 조작과 겹친 일시 충돌일 수 있어 알리지 않는다. */
    static final int PERSISTENT_AFTER = 3;

    private final ApplicationEventPublisher eventPublisher;

    private final Map<UUID, Stall> stalls = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<UUID, Stall> eldest) {
                    return size() > MAX_ENTRIES;
                }
            });

    /** 연달아 실패한 횟수, 처음 실패한 때, 그 실패들이 쌓인 구간을 가리키는 진행의 마지막 전이 시각. */
    public record Stall(int failures, LocalDateTime since, LocalDateTime transitionAt) {

        /** 운영자에게 알릴 만큼 이어졌는가. */
        public boolean persistent() {
            return failures >= PERSISTENT_AFTER;
        }

        /** 그 진행의 마지막 전이 뒤에 쌓인 실패인가. 이어서 셀지와 화면에 보일지를 이 판정 하나로 정한다. */
        public boolean sinceLastTransitionOf(ProvisioningProgress progress) {
            return Objects.equals(transitionAt, progress.getLastTransitionAt());
        }

        private Stall again() {
            return new Stall(failures + 1, since, transitionAt);
        }
    }

    /** 그 진행의 한 주기가 실패했다. 전이가 바뀌었으면 처음부터 다시 센다. 알릴 만큼이 된 그때 화면으로 신호를 보낸다. */
    public void failed(ProvisioningProgress progress, LocalDateTime at) {
        UUID guestId = progress.getGuestServer().getId();
        Stall stall = stalls.merge(guestId, new Stall(1, at, progress.getLastTransitionAt()),
                (known, first) -> known.sinceLastTransitionOf(progress) ? known.again() : first);
        if (stall.failures() == PERSISTENT_AFTER) {
            eventPublisher.publishEvent(new GuestServerChangedEvent(guestId));
        }
    }

    /** 한 주기가 끝까지 갔다. 적어 둔 실패를 지우고, 알리던 중이었으면 화면으로 신호를 보낸다. */
    public void recovered(UUID guestId) {
        Stall cleared = stalls.remove(guestId);
        if (cleared != null && cleared.persistent()) {
            eventPublisher.publishEvent(new GuestServerChangedEvent(guestId));
        }
    }

    public Optional<Stall> of(UUID guestId) {
        return Optional.ofNullable(stalls.get(guestId));
    }
}
