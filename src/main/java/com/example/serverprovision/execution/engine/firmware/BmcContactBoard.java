package com.example.serverprovision.execution.engine.firmware;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 굽기 단계의 BMC 접촉 기록판. 닿지 못하는 것이 이어지는지를 화면이 알릴 수 있게 메모리에 적는다.
 * 실패로 닫는 판정은 여기 값을 쓰지 않고 진행의 전이 시각으로 한다. 그래서 앱을 재기동해 기록이 비어도 판정은 같다.
 */
@Component
@RequiredArgsConstructor
public class BmcContactBoard {

    private static final int MAX_ENTRIES = 512;
    private static final String WARN_AFTER_KEY = "provision.execution.bmc-contact.warn-after-failures";
    private static final int DEFAULT_WARN_AFTER = 3;
    private static final String REBOOT_GRACE_KEY = "provision.execution.bmc-contact.reboot-grace";
    private static final Duration DEFAULT_REBOOT_GRACE = Duration.ofMinutes(5);

    private final Environment environment;

    private final Map<UUID, BmcContact> contacts = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<UUID, BmcContact> eldest) {
                    return size() > MAX_ENTRIES;
                }
            });

    /** BMC 를 한 번 불러 본 결과를 적는다. {@code waitAnchor} 는 그 진행의 마지막 전이 시각이다. */
    public void record(UUID serverId, BmcContactEffect effect, LocalDateTime waitAnchor, LocalDateTime at) {
        contacts.compute(serverId, (id, known) -> effect.apply(known, waitAnchor, at));
    }

    public Optional<BmcContact> of(UUID serverId) {
        return Optional.ofNullable(contacts.get(serverId));
    }

    /** 회수한 서버의 기록을 지운다. 다시 투입한 화면이 지난 집행의 접촉으로 말하지 않게 한다. */
    public void clear(UUID serverId) {
        contacts.remove(serverId);
    }

    /**
     * 지금 대기에서의 접촉 상태. BMC 를 굽고 재기동을 기다리는 동안의 침묵은 정상이라 횟수가 아니라 여유 시간으로 본다.
     *
     * @param waitAnchor        지금 진행의 마지막 전이 시각. 기록이 다른 대기의 것이면 아직 불러 보지 않은 것이다
     * @param bmcRebootExpected BMC 를 굽는 중이거나 구운 직후인가
     */
    public BmcContactStatus statusOf(BmcContact contact, LocalDateTime waitAnchor, boolean bmcRebootExpected,
                                     LocalDateTime now) {
        if (contact == null || !contact.inWait(waitAnchor)) {
            return BmcContactStatus.UNKNOWN;
        }
        if (contact.consecutiveFailures() == 0) {
            return BmcContactStatus.REACHED;
        }
        boolean persistent = bmcRebootExpected
                ? !now.isBefore(contact.unreachableSince().plus(rebootGrace()))
                : contact.consecutiveFailures() >= warnAfterFailures();
        return persistent ? BmcContactStatus.WARNING : BmcContactStatus.RETRYING;
    }

    /** BMC 를 구운 뒤 침묵을 정상으로 보는 시간. 화면의 재기동 판독도 이 값을 쓴다. */
    public Duration rebootGrace() {
        String raw = environment.getProperty(REBOOT_GRACE_KEY);
        return raw == null || raw.isBlank() ? DEFAULT_REBOOT_GRACE : DurationStyle.detectAndParse(raw);
    }

    private int warnAfterFailures() {
        return environment.getProperty(WARN_AFTER_KEY, Integer.class, DEFAULT_WARN_AFTER);
    }
}
