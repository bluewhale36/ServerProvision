package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * BIOS 자료 수집의 시한. 굽기와 복귀의 시한은 프로비저닝의 굽기와 같은 설정을 쓴다.
 * 버전 확인의 유예만 수집에 따로 있다. 굽기 직후의 BMC 가 옛 버전을 잠깐 답할 수 있어 곧바로 닫지 않는다.
 */
@Component
@RequiredArgsConstructor
public class CollectionTimeouts {

    private static final String VERIFY_SETTLE_KEY = "provision.execution.collection.verify-settle";
    private static final Duration DEFAULT_VERIFY_SETTLE = Duration.ofMinutes(3);
    private static final String MATERIAL_RECEIVE_KEY = "provision.execution.collection.material-receive";
    private static final Duration DEFAULT_MATERIAL_RECEIVE = Duration.ofMinutes(3);
    private static final String POWER_OFF_KEY = "provision.execution.collection.power-off-confirm";
    private static final Duration DEFAULT_POWER_OFF_CONFIRM = Duration.ofMinutes(3);

    private final FlashTimeoutPolicy flashTimeoutPolicy;
    private final Environment environment;

    public Duration flashLimit() {
        return flashTimeoutPolicy.limitFor(FirmwareAxis.BIOS);
    }

    public Duration returnLimit() {
        return flashTimeoutPolicy.returnLimit();
    }

    public Duration verifySettle() {
        return durationOf(VERIFY_SETTLE_KEY, DEFAULT_VERIFY_SETTLE);
    }

    /** 버전을 확인한 뒤 자료 둘을 받을 때까지 기다리는 시간. BMC 가 답하지 않으면 이 안에서 다시 받는다. */
    public Duration materialReceive() {
        return durationOf(MATERIAL_RECEIVE_KEY, DEFAULT_MATERIAL_RECEIVE);
    }

    /** 전원을 끄라고 보낸 뒤 꺼진 것을 읽을 때까지 기다리는 시간. */
    public Duration powerOffConfirm() {
        return durationOf(POWER_OFF_KEY, DEFAULT_POWER_OFF_CONFIRM);
    }

    public boolean isExpired(LocalDateTime since, Duration limit, LocalDateTime now) {
        return flashTimeoutPolicy.isExpired(since, limit, now);
    }

    private Duration durationOf(String key, Duration fallback) {
        String raw = environment.getProperty(key);
        return raw == null || raw.isBlank() ? fallback : DurationStyle.detectAndParse(raw);
    }
}
