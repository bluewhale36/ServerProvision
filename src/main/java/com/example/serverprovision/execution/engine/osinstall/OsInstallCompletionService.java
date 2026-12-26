package com.example.serverprovision.execution.engine.osinstall;

import com.example.serverprovision.execution.dto.response.OsInstallCompletionResponse;
import com.example.serverprovision.execution.engine.phase.PhaseCursorAdvancer;
import com.example.serverprovision.execution.dto.request.OsInstallErrorReportRequest;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.exception.AgentReportRejectedException;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.GuestPrincipalLoader;
import com.example.serverprovision.global.security.springsecurity.guest.GuestPrincipal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 설치된 OS 가 보내는 완료 보고의 계열 공통 흐름이다. 순서는 이 클래스가 정하고, 계열은 행을 닫는 법과 닫은 뒤의 뒷정리만 정한다.
 * 받아들인 보고 뒤에는 게스트 토큰을 없애므로(HF57) 응답을 받지 못한 게스트가 다시 보낸 같은 보고는 인증에서 401 을 받는다.
 * 중복 보고의 200 no-op 은 토큰이 남아 있는 서버(HF57 전에 완료된 서버)의 재전송에만 닿는다.
 *
 * @param <Q> 계열의 보고 본문
 */
@Slf4j
public abstract class OsInstallCompletionService<Q> {

    private final GuestPrincipalLoader guestPrincipalLoader;
    private final ProvisioningProgressRepository progressRepository;
    private final PhaseCursorAdvancer cursorAdvancer;
    private final ApplicationEventPublisher eventPublisher;

    protected OsInstallCompletionService(GuestPrincipalLoader guestPrincipalLoader,
                                         ProvisioningProgressRepository progressRepository,
                                         PhaseCursorAdvancer cursorAdvancer, ApplicationEventPublisher eventPublisher) {
        this.guestPrincipalLoader = guestPrincipalLoader;
        this.progressRepository = progressRepository;
        this.cursorAdvancer = cursorAdvancer;
        this.eventPublisher = eventPublisher;
    }

    /** 이 계열의 원장. */
    protected abstract OsInstallLedger ledger();

    /** 열린 서빙 행을 보고 내용으로 닫는다. 돌려준 문자열은 로그 한 줄에 그대로 붙는다. */
    protected abstract String close(GuestServer server, ProvisioningHistory row, Q report, LocalDateTime now);

    /** 닫은 뒤의 뒷정리(서빙 토큰 회수 등). */
    protected abstract void afterClosed(GuestServer server, ProvisioningHistory row);

    /** 커서를 옮긴 뒤 같은 보고로 끝낼 수 있는 다음 phase 를 닫는다. 기본은 없다(RHEL · Ubuntu 는 OS 설정을 닫는다). */
    protected void afterAdvanced(GuestServer server, ProvisioningProgress progress, Q report, LocalDateTime now) {
    }

    /**
     * 순서는 신원 로드, 중복이면 no-op, 진행 상태 · 커서 · 열린 행 확인(아니면 409), 닫기, 뒷정리, 커서 전진 또는 종단,
     * 같은 보고로 끝나는 다음 phase, 변경 이벤트다.
     * 신원이 없으면 500 이다. 게스트 체인이 이미 인증했으므로 데이터 손상이다.
     */
    @Transactional
    public OsInstallCompletionResponse complete(GuestPrincipal guest, Q report) {
        GuestServer server = guestPrincipalLoader.require(guest);
        ProvisioningProgress progress = requireProgress(server);
        UUID id = server.getId();
        Optional<ProvisioningHistory> running = ledger().latestRunning(id);
        if (running.isEmpty() && alreadyCompleted(id)) {
            publishChanged(id);
            log.info("[{}] {} — 완료 보고 중복(no-op)", ledger().origin().logTag(), id);
            return responseOf(false, progress);
        }
        ProvisioningHistory row = admit(id, progress, server, running);
        LocalDateTime now = LocalDateTime.now();
        String summary = close(server, row, report, now);
        afterClosed(server, row);
        cursorAdvancer.advanceOrComplete(progress, id, now);
        afterAdvanced(server, progress, report, now);
        // 완료 보고를 받아들였으니 게스트가 서버에 더 보고할 일이 없다. 설치된 디스크에 남은 토큰이 통하지 않게 여기서 없앤다(HF57).
        // 응답을 잃고 다시 온 같은 보고는 인증에서 401 을 받고, 보고 스크립트는 401 을 끝으로 본다.
        server.retireToken();
        publishChanged(id);
        log.info("[{}] {} — 설치 완료 보고 : {}, {}", ledger().origin().logTag(), id, summary,
                progress.isCompleted() ? "종단" : progress.isFailed() ? "실패 " + progress.currentPhase()
                        : "다음 phase " + progress.currentPhase());
        return responseOf(true, progress);
    }

    /**
     * 설치 프로그램의 오류 보고(E4-1-c-5). 완료 보고와 같은 확인을 거쳐 열린 서빙 행을 INSTALLER_ERROR 로 닫고 설치 단계를 실패로
     * 바꾼 뒤 같은 뒷정리를 한다. 시한을 기다리지 않고 운영자가 바로 재시도를 고를 수 있게 하는 것이 목적이다. 같은 보고가 다시
     * 오면(이미 이 사유로 닫힘) no-op 이다.
     */
    @Transactional
    public OsInstallCompletionResponse reportInstallerError(GuestPrincipal guest, OsInstallErrorReportRequest report) {
        GuestServer server = guestPrincipalLoader.require(guest);
        ProvisioningProgress progress = requireProgress(server);
        UUID id = server.getId();
        Optional<ProvisioningHistory> running = ledger().latestRunning(id);
        if (running.isEmpty() && alreadyFailedByInstaller(id)) {
            log.info("[{}] {} — 설치 오류 보고 중복(no-op)", ledger().origin().logTag(), id);
            return responseOf(false, progress);
        }
        ProvisioningHistory row = admit(id, progress, server, running);
        LocalDateTime now = LocalDateTime.now();
        InstallerErrorCause.Diagnosis diagnosis = InstallerErrorCause.diagnose(report.logTail(), definitionPackagesOf(id));
        ledger().failByInstaller(server, progress, row, report.installerLog(), diagnosis, now);
        afterClosed(server, row);
        publishChanged(id);
        log.warn("[{}] {} — 설치 프로그램 오류 보고로 실패 전환 : stage={}, cause={}", ledger().origin().logTag(), id, report.stage(),
                diagnosis.cause());
        return responseOf(true, progress);
    }

    /** 원인 분류에 쓰는 정의서의 추가 패키지 이름(HF56). OS 설정 단계가 있는 계열만 값이 있다. */
    protected List<String> definitionPackagesOf(UUID guestServerId) {
        return List.of();
    }

    private boolean alreadyFailedByInstaller(UUID guestServerId) {
        return ledger().latestOf(guestServerId).map(ledger()::reasonOf)
                .filter(OsInstallFailure.INSTALLER_ERROR.code()::equals).isPresent();
    }

    private boolean alreadyCompleted(UUID guestServerId) {
        return ledger().latestOf(guestServerId).filter(ledger()::isCompletedRow).isPresent();
    }

    /** 보고를 받을 수 있는 상태인지 본다. 프로비저닝 중이고 커서가 OS 설치이며 열린 행이 있어야 한다. */
    private ProvisioningHistory admit(UUID id, ProvisioningProgress progress, GuestServer server,
                                      Optional<ProvisioningHistory> running) {
        if (GuestServerStatus.derive(progress, server.getDecommissionedAt()) != GuestServerStatus.PROVISIONING) {
            throw AgentReportRejectedException.notProvisioning(id);
        }
        if (progress.currentPhase() != ProvisioningPhase.OS_INSTALLING) {
            throw AgentReportRejectedException.phaseMismatch(id, ProvisioningPhaseStep.OS_INSTALLING, progress.getCurrentStep());
        }
        return running.orElseThrow(() -> AgentReportRejectedException.noOpenStep(id, ProvisioningPhaseStep.OS_INSTALLING));
    }

    /** 다음 phase 는 아직 갈 곳이 있을 때만 싣는다. 같은 보고로 실패하면 커서가 실패 지점에 남으므로 null 이다(E4-1-b-7 CP5 O-2). */
    private static OsInstallCompletionResponse responseOf(boolean closed, ProvisioningProgress progress) {
        return new OsInstallCompletionResponse(closed, progress.isCompleted(),
                progress.isCompleted() || progress.isFailed() ? null : progress.currentPhase());
    }

    private void publishChanged(UUID guestServerId) {
        eventPublisher.publishEvent(new GuestServerChangedEvent(guestServerId));
    }

    private ProvisioningProgress requireProgress(GuestServer server) {
        return progressRepository.findByGuestServer_Id(server.getId())
                .orElseThrow(() -> new IllegalStateException(
                        "provisioning_progress 1:1 불변 위반 — 등록 seed 누락. guestServerId=" + server.getId()));
    }
}
