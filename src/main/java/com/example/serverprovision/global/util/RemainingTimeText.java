package com.example.serverprovision.global.util;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 시한까지 남은 시간의 화면 표기. 서버 상세의 모든 대기가 이 한 곳의 꼴을 쓴다.
 * 분은 올림하고, 60분 이상이면 시간과 분으로 쓴다.
 */
public final class RemainingTimeText {

    private static final DateTimeFormatter SAME_DAY = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter OTHER_DAY = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private static final long MINUTES_PER_HOUR = 60;
    private static final long SECONDS_PER_MINUTE = 60;
    private static final String OVER = "시한 경과";

    private RemainingTimeText() {
    }

    /**
     * 시한 시각까지의 표기. 시한 시각을 함께 적는다. 화면이 오래 갱신되지 않아도 시각은 낡지 않는다.
     * 시한이 지났으면 지났다고 적는다.
     */
    public static String until(LocalDateTime deadline, LocalDateTime now) {
        long seconds = Duration.between(now, deadline).getSeconds();
        String clock = deadline.format(deadline.toLocalDate().equals(now.toLocalDate()) ? SAME_DAY : OTHER_DAY);
        if (isOver(deadline, now)) {
            return OVER + "(" + clock + ")";
        }
        long minutes = (seconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE;
        return ofMinutes(minutes) + "(" + clock + " 까지)";
    }

    /**
     * 시한이 지났는가. 표기와 화면의 다른 판정이 같은 경계를 쓰게 이 한 곳에서 정한다.
     * 초 아래를 버리므로 1 초가 남지 않았으면 지난 것으로 본다.
     */
    public static boolean isOver(LocalDateTime deadline, LocalDateTime now) {
        return Duration.between(now, deadline).getSeconds() <= 0;
    }

    /** 남은 분만 아는 자리의 표기. 남은 분이 없으면 지났다고 적는다. */
    public static String ofMinutes(long minutes) {
        return minutes <= 0 ? OVER : "남은 시간 " + span(minutes);
    }

    private static String span(long minutes) {
        if (minutes < MINUTES_PER_HOUR) {
            return minutes + "분";
        }
        long hours = minutes / MINUTES_PER_HOUR;
        long rest = minutes % MINUTES_PER_HOUR;
        return rest == 0 ? hours + "시간" : hours + "시간 " + rest + "분";
    }
}
