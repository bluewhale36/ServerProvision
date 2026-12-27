package com.example.serverprovision.execution.engine;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.firmware.FlashWaitKind;
import com.example.serverprovision.execution.engine.raid.RaidLedger;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** 서버를 실패로 닫으면 앱 로그에 단계와 까닭이 한 줄 남는 것을 고정한다(2026-12-27 실기 R2). */
class FailureTransitionLogTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 27, 13, 14);

    private final Logger logger = (Logger) LoggerFactory.getLogger("com.example.serverprovision.execution.engine");
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
    private final ProvisioningHistoryRecorder recorder = mock(ProvisioningHistoryRecorder.class);
    private final FlashLedger flashLedger = new FlashLedger(recorder);
    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();

    @BeforeEach
    void attach() {
        lines.start();
        logger.addAppender(lines);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(lines);
    }

    @Test
    @DisplayName("BMC 신원 재확인의 시한 만료는 단계, 사유 코드, 문장을 남긴다")
    void identityWaitExpired() {
        flashLedger.failWait(server, progressAt(ProvisioningPhaseStep.BIOS_UPDATING), FlashWaitKind.values()[0],
                FlashLedger.BMC_UNREACHABLE, "BMC 에 닿지 못했습니다.", NOW);

        assertThat(only()).isEqualTo("[flash] " + server.getId()
                + " — 실패 전환 : step=BIOS_UPDATING, reason=bmc-unreachable, detail=BMC 에 닿지 못했습니다.");
    }

    @Test
    @DisplayName("복귀 시한 만료도 남긴다")
    void returnTimeout() {
        flashLedger.failAtCursor(server, progressAt(ProvisioningPhaseStep.BMC_UPDATING), FlashLedger.RETURN_TIMEOUT, "복귀 없음", NOW);

        assertThat(only()).contains("step=BMC_UPDATING, reason=return-timeout");
    }

    @Test
    @DisplayName("펌웨어 하나의 실패는 커서가 아니라 그 펌웨어의 단계로 남긴다")
    void axisFailure() {
        flashLedger.failAxis(server, progressAt(ProvisioningPhaseStep.BIOS_UPDATING), FirmwareAxis.BMC,
                FlashLedger.VERIFY_MISMATCH, "버전 다름", NOW);

        assertThat(only()).contains("step=BMC_UPDATING, reason=verify-mismatch");
    }

    @Test
    @DisplayName("열린 굽기 기록의 실패도 남긴다")
    void openFlashFailure() {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING, NOW,
                ProvisioningHistory.flashTargetMeta("F12", 1L, "/task/1"));

        flashLedger.failFlash(row, progressAt(ProvisioningPhaseStep.BIOS_UPDATING), FlashLedger.FLASH_EXCEPTION, "굽기 실패", NOW);

        assertThat(row.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(only()).contains("step=BIOS_UPDATING, reason=flash-exception, detail=굽기 실패");
    }

    @Test
    @DisplayName("RAID 실패는 게스트가 보고한 줄바꿈이 있어도 한 줄로 남는다")
    void raidFailure() {
        new RaidLedger(recorder, mock(ProvisioningHistoryRepository.class), new tools.jackson.databind.ObjectMapper())
                .failInstant(server, progressAt(ProvisioningPhaseStep.RAID_VERIFYING), ProvisioningPhaseStep.RAID_VERIFYING,
                        RaidLedger.RESULT_MISMATCH, "첫 줄\n둘째 줄", NOW);

        assertThat(only()).contains("step=RAID_VERIFYING", "RESULT_MISMATCH", "첫 줄").doesNotContain("\n");
    }

    @Test
    @DisplayName("진단 환경이 보낸 사유는 코드 꼴일 때만 읽는다")
    void agentReasonOnlyWhenCode() {
        assertThat(reported("{\"reason\":\"TOOL_MISSING\"}").agentFailureReason()).contains("TOOL_MISSING");
        assertThat(reported("{\"reason\":\"가짜\\n줄\"}").agentFailureReason()).isEmpty();
        assertThat(reported(null).agentFailureReason()).isEmpty();
    }

    private ProvisioningHistory reported(String meta) {
        return ProvisioningHistory.instant(server, ProvisioningPhaseStep.RAID_APPLYING, ProvisioningStatus.FAILED, meta, NOW);
    }

    private ProvisioningProgress progressAt(ProvisioningPhaseStep step) {
        return ProvisioningProgress.builder().id(UUID.randomUUID()).guestServer(server).currentStep(step)
                .startedAt(NOW).lastTransitionAt(NOW).build();
    }

    private String only() {
        assertThat(lines.list).hasSize(1);
        return lines.list.getFirst().getFormattedMessage();
    }
}
