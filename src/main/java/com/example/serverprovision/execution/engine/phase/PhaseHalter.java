package com.example.serverprovision.execution.engine.phase;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 게스트 보고 없이 진행이 멈췄을 때의 뒷정리. 회수, 수동 실패 전환, 자원 대기 시한 만료가 함께 쓰는 진입점이다.
 * 멈춘 뒤에는 게스트의 종료 보고를 받지 않으므로 여기서 닫지 않은 기록은 화면에 '작업 중' 으로 남는다.
 * 단계 실행기마다 맡기지 않는 것은 새 실행기가 빠뜨려도, 실행기가 없는 단계여도 닫히게 하기 위해서다(HF71).
 */
@Component
@RequiredArgsConstructor
public class PhaseHalter {

    private final PhaseExecutorRegistry phaseExecutorRegistry;
    private final ProvisioningHistoryRepository provisioningHistoryRepository;

    /**
     * 실행기의 뒷정리가 먼저다. OS 설치는 자기 사유 코드로 기록을 닫고 화면이 그 코드를 읽는다. 여기서는 그 뒤에 남은 열린 기록만 닫는다.
     *
     * @param now 회수 시각이나 실패 시각과 같은 값. 화면이 같은 시각에 닫힌 기록을 이번 멈춤의 결과로 읽는다
     */
    public void halt(GuestServer server, ProvisioningProgress progress, PhaseHaltCause cause, LocalDateTime now) {
        phaseExecutorRegistry.notifyHalted(server, progress, cause, now);
        provisioningHistoryRepository.findAllByGuestServer_IdAndStatus(server.getId(), ProvisioningStatus.RUNNING)
                .forEach(open -> open.closeHalted(cause.detail(), now));
    }
}
