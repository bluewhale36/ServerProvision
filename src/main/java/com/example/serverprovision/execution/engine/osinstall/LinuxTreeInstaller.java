package com.example.serverprovision.execution.engine.osinstall;

import com.example.serverprovision.execution.engine.boot.IpxeScripts;
import com.example.serverprovision.execution.engine.phase.PhaseHaltCause;
import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReport;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.installtree.enums.InstallMediaLayout;
import com.example.serverprovision.execution.installtree.service.InstallTreeManager;
import com.example.serverprovision.execution.installtree.vo.InstallTree;
import com.example.serverprovision.execution.installtree.vo.TreeAcquisition;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * 설치 트리를 쓰는 리눅스 설치(RHEL kickstart · Ubuntu autoinstall)의 공통 흐름(E4-1-b-4-2 의 RHEL 설치기를 E4-1-c-4 에서 올림).
 * 처음 부팅하면 설치 트리를 확보하고, 트리가 정의서와 같은 배포판 · 판이면 설치 설정을 렌더해 토큰과 함께 두고 설치 체인을 낸다.
 * 트리를 푸는 중이면 기다리게 하고, 확보에 실패하거나 판이 다르면 설치 단계를 실패로 닫는다. 착수 뒤 판정은 {@link OsInstallCycle}
 * 가 하고, 행을 닫을 때마다 토큰을 회수하고 트리 보유를 반납한다. 트리 확보는 {@link #bootScript} 에서만 한다(조회마다 추출이
 * 시작되면 안 된다, D-5). 계열은 트리 배치 · 렌더 · 체인 스크립트만 채운다.
 *
 * @param <T> 계열의 렌더 재료
 * @param <S> 계열의 서빙 내용(토큰이 가리키는 것)
 */
@Slf4j
public abstract class LinuxTreeInstaller<T, S extends TreeServing> implements OsFamilyInstaller {

    public static final String DISK_NOT_CONFIDENT_WIRE = "disk selection not confident";

    private final LinuxInstallReadinessResolver<T> resolver;
    private final InstallTreeManager treeManager;
    private final LinuxInstallLedger ledger;
    private final ServingTokenRegistry<S> tokenRegistry;
    private final OsInstallTimeoutPolicy timeoutPolicy;
    private final GuestServerDetailRepository detailRepository;
    private final OsInstallCycle cycle;

    protected LinuxTreeInstaller(LinuxInstallReadinessResolver<T> resolver, InstallTreeManager treeManager,
                                 LinuxInstallLedger ledger, ServingTokenRegistry<S> tokenRegistry,
                                 OsInstallTimeoutPolicy timeoutPolicy, GuestServerDetailRepository detailRepository) {
        this.resolver = resolver;
        this.treeManager = treeManager;
        this.ledger = ledger;
        this.tokenRegistry = tokenRegistry;
        this.timeoutPolicy = timeoutPolicy;
        this.detailRepository = detailRepository;
        this.cycle = new OsInstallCycle(ledger, timeoutPolicy, this::releaseServing);
    }

    /**
     * 첫 부팅 보고의 주소와 신원(E4-1-b-5). 토큰은 Windows 완료 보고와 같은 영구 게스트 토큰이고, 시리얼은 콘솔 배너에만 쓴다.
     *
     * @param reportPath 계열의 완료 보고 창구 경로
     */
    protected FirstBootReport firstBootReportOf(GuestServer server, String reportPath) {
        String boardSerial = detailRepository.findByGuestServer_Id(server.getId())
                .map(GuestServerDetail::getBoardSerial).orElse(null);
        return FirstBootReport.of(tokenRegistry.baseUrl(), reportPath, server.issueTokenIfAbsent(), server.getSystemUUID(),
                boardSerial, server.getId());
    }

    /** 앱 기준 주소에 붙인 게스트 창구 주소. */
    protected String agentUrl(String path) {
        return tokenRegistry.baseUrl() + path;
    }

    /** 이 계열이 ISO 에서 꺼내는 매체 모양. */
    protected abstract InstallMediaLayout layout();

    /** 트리가 정의서와 맞을 때 설치 설정을 렌더해 서빙 내용을 만든다. 토큰은 설정이 자기 주소를 품도록 미리 뽑아 넘긴다. */
    protected abstract S render(GuestServer server, UUID token, InstallResolution.Ready<T> ready, InstallTree tree, InstallDisk disk);

    /** 서빙 내용으로 게스트에게 낼 iPXE 설치 체인 스크립트. */
    protected abstract String chainScript(UUID token, S serving, String reentryUrl);

    /** 정의서가 게이트를 지난 뒤 바뀐 드문 경우의 대기 사유(wire). */
    protected String targetMissingWire() {
        return ledger.origin().consoleLabel() + " target missing (no active assignment)";
    }

    @Override
    public OsInstallLedger ledger() {
        return ledger;
    }

    @Override
    public OsInstallTimeoutPolicy timeoutPolicy() {
        return timeoutPolicy;
    }

    @Override
    public boolean owns(ProvisioningHistory row) {
        return ledger.owns(row);
    }

    @Override
    public boolean claims(UUID guestServerId) {
        return resolver.claims(guestServerId);
    }

    @Override
    public PhaseReadiness readiness(GuestServer server, ProvisioningProgress progress) {
        return resolver.readiness(server.getId());
    }

    @Override
    public String bootScript(GuestServer server, ProvisioningProgress progress, String reentryUrl) {
        UUID id = server.getId();
        LocalDateTime now = LocalDateTime.now();
        Optional<ProvisioningHistory> running = cycle.runningRow(id, progress);
        if (running.isPresent()) {
            return cycle.reentry(server, progress, running.get(), reentryUrl, now);
        }
        Optional<LinuxInstallReadinessResolver.Resolved<T>> resolved = resolver.resolve(id);
        if (resolved.isEmpty()) {
            return IpxeScripts.shortageHold(targetMissingWire(), reentryUrl);
        }
        LinuxInstallReadinessResolver.Resolved<T> r = resolved.get();
        if (r.readiness().isBlocked()) {
            return IpxeScripts.shortageHold(r.readiness().wire(), reentryUrl);
        }
        if (!(r.disk() instanceof InstallDiskSelection.Selection.Confident confident)) {
            // RAID 구성 뒤에 정해지는 디스크는 준비도를 막지 않는다. 렌더에는 확정 디스크가 필요하므로 여기서 세운다.
            return IpxeScripts.shortageHold(DISK_NOT_CONFIDENT_WIRE, reentryUrl);
        }
        InstallResolution.Ready<T> ready = r.resolution().ready().orElseThrow();   // 준비도가 막히지 않았으면 해석이 성립했다
        return switch (treeManager.acquire(ready.media().isoId(), id, layout())) {
            case TreeAcquisition.Preparing preparing -> IpxeScripts.installTreePreparing(ledger.origin().consoleLabel(), reentryUrl);
            case TreeAcquisition.Failed failed ->
                    failBeforeServing(server, progress, new TreeInstallFailure.TreeUnavailable(failed.reason()), reentryUrl, now);
            case TreeAcquisition.Ready tree -> serve(server, progress, ready, tree.tree(), confident.disk(), reentryUrl, now);
        };
    }

    /** 트리가 정의서와 같은 배포판 · 판이면 렌더하고 토큰을 발급한다. 다르면 실패로 닫는다(b-2 개정 5 · Q4). */
    private String serve(GuestServer server, ProvisioningProgress progress, InstallResolution.Ready<T> ready, InstallTree tree,
                         InstallDisk disk, String reentryUrl, LocalDateTime now) {
        InstallMedia media = ready.media();
        if (!media.matches(tree.release())) {
            treeManager.release(media.isoId(), server.getId());   // Ready 로 보유자가 됐으므로 반납한다
            return failBeforeServing(server, progress,
                    new TreeInstallFailure.ReleaseMismatch(tree.release().label(), media.osLabel()), reentryUrl, now);
        }
        UUID token = UUID.randomUUID();
        S serving;
        try {
            serving = render(server, token, ready, tree, disk);
        } catch (RuntimeException renderError) {
            // HF64 — 렌더는 정적 렌더러와 URL 조립뿐이라 트랜잭션 경계를 넘지 않는다. 여기서 닫지 않으면 PXE 예외 경계가 재시도 스크립트로 바꿔
            // 원장 · 화면에 아무것도 남지 않는다(HF55 CP5 F-R1).
            log.error("[{}] {} — 설치 설정 렌더 실패", ledger.origin().logTag(), server.getId(), renderError);
            treeManager.release(media.isoId(), server.getId());
            return failBeforeServing(server, progress, new TreeInstallFailure.RenderFailed(), reentryUrl, now);
        }
        tokenRegistry.issue(server.getId(), token, serving);
        return chainScript(token, serving, reentryUrl);
    }

    /** 서빙 전에 정해진 실패. 단발 실패 행을 적고 실패 안내 스크립트를 낸다. */
    private String failBeforeServing(GuestServer server, ProvisioningProgress progress, TreeInstallFailure reason,
                                     String reentryUrl, LocalDateTime now) {
        ledger.failBeforeServing(server, progress, reason, reason.screenMessage().orElse(""), now);
        log.warn("[{}] {} — 서빙 전 실패 전환 : reason={}", ledger.origin().logTag(), server.getId(), reason.code());
        return cycle.failedScript(reason, reentryUrl);
    }

    /**
     * dispatcher 가 이 설치기의 스크립트를 내주기로 한 직후(같은 트랜잭션). 열린 행이 있으면 재진입을 적는다. 열린 행이 없는데
     * 살아 있는 토큰이 있으면 bootScript 가 방금 설치 체인을 낸 것이므로 착수를 적는다. 토큰은 행을 닫을 때마다 회수되므로,
     * 열린 행 없이 남은 토큰은 방금 발급한 것뿐이다.
     */
    @Override
    public void onBootScriptServed(GuestServer server, ProvisioningProgress progress, LocalDateTime now) {
        if (progress.isFailed() || progress.isCompleted()) {
            return;
        }
        UUID id = server.getId();
        Optional<ProvisioningHistory> running = cycle.runningRow(id, progress);
        if (running.isPresent()) {
            cycle.recordReentry(server, running.get(), now);
            return;
        }
        Optional<S> serving = tokenRegistry.currentOf(id);
        if (serving.isEmpty()) {
            return;                                    // 대기 스크립트를 냈다. 착수 아님
        }
        long isoId = serving.get().media().isoId();
        cycle.supersedeStale(server, now).flatMap(ledger::isoOf)
                .filter(staleIso -> staleIso != isoId)
                .ifPresent(staleIso -> treeManager.release(staleIso, id));   // 옛 서빙만 잡고 있던 다른 ISO 트리
        progress.positionAt(ProvisioningPhaseStep.OS_INSTALLING, now);
        ledger.openServed(server, serving.get(), now);
        log.info("[{}] {} — 설치 체인 서빙 = 착수 : iso={}, release={}, tree={}, disk={}", ledger.origin().logTag(), id, isoId,
                serving.get().media().osLabel(), serving.get().tree().release().label(), serving.get().disk().byIdName());
    }

    /**
     * 설치 프로그램이 받을 서빙 내용. 그 토큰의 게스트가 설치 중(열린 행)일 때만 낸다. 실패로 닫힌 서버의 비밀번호 해시가 토큰
     * 회수 전 틈에도 열려 있지 않게 원장을 함께 본다.
     */
    public Optional<S> servingWhileInstalling(UUID token) {
        boolean installing = tokenRegistry.guestOf(token).flatMap(ledger::latestRunning).isPresent();
        return installing ? tokenRegistry.resolve(token) : Optional.empty();
    }

    @Override
    public void onHalted(GuestServer server, ProvisioningProgress progress, PhaseHaltCause cause, LocalDateTime now) {
        cycle.halted(server, cause, now);
    }

    @Override
    public boolean sweep(GuestServer server, ProvisioningProgress progress, ProvisioningHistory openRow, LocalDateTime now) {
        return cycle.sweep(server, progress, openRow, now);
    }

    /** 완료 보고가 행을 닫은 뒤의 뒷정리. 실패로 닫을 때와 같다. */
    public void releaseAfterCompletion(GuestServer server) {
        releaseServing(server);
    }

    /**
     * 행을 닫은 뒤의 뒷정리. 토큰을 회수하고 그 게스트가 보유자로 올라 있는 트리를 모두 놓는다. ISO 를 찾아 반납하지 않는 것은,
     * 트리를 푸는 중에 멈추면 행도 토큰도 없고, 결손 대기로 멈췄으면 정의서 해석까지 막혀 반납할 ISO 를 알 수 없기 때문이다.
     */
    private void releaseServing(GuestServer server) {
        tokenRegistry.revoke(server.getId());
        treeManager.releaseHolder(server.getId());
    }
}
