package com.example.serverprovision.global.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class RemainingTimeTextTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 13, 14, 2, 30);

    @Test
    @DisplayName("분은 올림하고 시한 시각을 함께 적는다")
    void minutesAreRoundedUpWithDeadlineClock() {
        assertThat(RemainingTimeText.until(NOW.plusSeconds(181), NOW)).isEqualTo("남은 시간 4분(14:05 까지)");
        assertThat(RemainingTimeText.until(NOW.plusSeconds(180), NOW)).isEqualTo("남은 시간 3분(14:05 까지)");
        assertThat(RemainingTimeText.until(NOW.plusSeconds(1), NOW)).isEqualTo("남은 시간 1분(14:02 까지)");
    }

    @Test
    @DisplayName("60분 이상이면 시간과 분으로 쓰고, 분이 0 이면 시간만 쓴다")
    void hoursAndMinutes() {
        assertThat(RemainingTimeText.ofMinutes(59)).isEqualTo("남은 시간 59분");
        assertThat(RemainingTimeText.ofMinutes(60)).isEqualTo("남은 시간 1시간");
        assertThat(RemainingTimeText.ofMinutes(100)).isEqualTo("남은 시간 1시간 40분");
        assertThat(RemainingTimeText.ofMinutes(2880)).isEqualTo("남은 시간 48시간");
    }

    @Test
    @DisplayName("시한이 다른 날이면 날짜를 함께 적는다")
    void otherDayDeadlineCarriesTheDate() {
        assertThat(RemainingTimeText.until(NOW.plusHours(48), NOW)).isEqualTo("남은 시간 48시간(12-15 14:02 까지)");
    }

    @Test
    @DisplayName("시한이 지났으면 지났다고 적는다")
    void pastDeadline() {
        assertThat(RemainingTimeText.until(NOW, NOW)).isEqualTo("시한 경과(14:02)");
        assertThat(RemainingTimeText.until(NOW.minusMinutes(3), NOW)).isEqualTo("시한 경과(13:59)");
    }

    @Test
    @DisplayName("HF48-1 지났는지의 경계: 1 초가 남지 않았으면 지난 것이고, 표기와 판정이 같은 경계를 쓴다")
    void isOver_sharesTheBoundaryWithTheText() {
        java.time.LocalDateTime halfSecondLeft = NOW.plusNanos(500_000_000L);
        assertThat(RemainingTimeText.isOver(halfSecondLeft, NOW)).isTrue();
        assertThat(RemainingTimeText.until(halfSecondLeft, NOW)).startsWith("시한 경과(");

        java.time.LocalDateTime oneSecondLeft = NOW.plusSeconds(1);
        assertThat(RemainingTimeText.isOver(oneSecondLeft, NOW)).isFalse();
        assertThat(RemainingTimeText.until(oneSecondLeft, NOW)).startsWith("남은 시간 1분(");
    }

    @Test
    @DisplayName("HF48-1 분만 아는 자리: 남은 분이 없으면 '남은 시간 0분' 이 아니라 지났다고 적는다")
    void ofMinutes_zeroOrLessIsOver() {
        assertThat(RemainingTimeText.ofMinutes(0)).isEqualTo("시한 경과");
        assertThat(RemainingTimeText.ofMinutes(-3)).isEqualTo("시한 경과");
        assertThat(RemainingTimeText.ofMinutes(1)).isEqualTo("남은 시간 1분");
    }
}
