package com.example.serverprovision.execution.engine.phase;

import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;

import java.time.LocalDateTime;

/**
 * 커서가 그 단계의 진입 자리로 옮겨졌다는 사실. 커서를 옮긴 트랜잭션 안에서 나간다.
 * 커서를 옮기는 쪽은 단계 실행기들이 주입받는 협력자라 실행기를 직접 부를 수 없다. 그래서 사실만 알리고 등록소가 받아 전한다.
 */
public record PhaseEnteredEvent(ProvisioningProgress progress, ProvisioningPhase phase, LocalDateTime at) {
}
