package com.example.serverprovision.execution.engine.osinstall;

import com.example.serverprovision.execution.dto.request.LinuxInstallCompletionRequest;
import com.example.serverprovision.execution.dto.request.OsSettingObservationRequest;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingCloser;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.engine.phase.PhaseCursorAdvancer;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.GuestPrincipalLoader;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * 트리 기반 리눅스 설치(RHEL · Ubuntu)의 첫 부팅 완료 보고 처리(E4-1-b-5, E4-1-c-5 에서 RHEL 에서 올림). 첫 부팅 보고로 열린 서빙 행을
 * 닫고, 서빙 토큰을 회수하고 설치 트리 보유를 반납한다. 루트 디스크와 시스템 UUID 는 계획과 대조해 사실로만 남긴다. 어긋나도 설치는
 * 끝났으므로 실패로 바꾸지 않는다. 계열마다 이 클래스를 상속한 빈 하나를 둔다.
 */
public abstract class LinuxInstallCompletionService extends OsInstallCompletionService<LinuxInstallCompletionRequest> {

    private final LinuxInstallLedger ledger;
    private final LinuxTreeInstaller<?, ?> installer;
    private final OsSettingCloser osSettingCloser;
    private final Function<UUID, Optional<OsSettingPlan>> osSettingPlan;

    /** @param osSettingPlan 활성 할당의 OS 설정 목표(계열 해석 공급자의 {@code osSettingFor}) */
    protected LinuxInstallCompletionService(GuestPrincipalLoader guestPrincipalLoader,
                                            ProvisioningProgressRepository progressRepository,
                                            PhaseCursorAdvancer cursorAdvancer, ApplicationEventPublisher eventPublisher,
                                            LinuxInstallLedger ledger, LinuxTreeInstaller<?, ?> installer,
                                            OsSettingCloser osSettingCloser, Function<UUID, Optional<OsSettingPlan>> osSettingPlan) {
        super(guestPrincipalLoader, progressRepository, cursorAdvancer, eventPublisher);
        this.ledger = ledger;
        this.installer = installer;
        this.osSettingCloser = osSettingCloser;
        this.osSettingPlan = osSettingPlan;
    }

    /** 정의서에 OS 설정이 있으면 같은 보고의 관측값으로 그 phase 도 닫는다(RHEL E4-1-b-7, Ubuntu E4-1-c-6). */
    @Override
    protected void afterAdvanced(GuestServer server, ProvisioningProgress progress, LinuxInstallCompletionRequest report,
                                 LocalDateTime now) {
        osSettingCloser.closeIfReached(server, progress, () -> osSettingPlan.apply(server.getId()),
                Optional.ofNullable(report.osSetting()).map(OsSettingObservationRequest::toObservation), now);
    }

    @Override
    protected List<String> definitionPackagesOf(UUID guestServerId) {
        return osSettingPlan.apply(guestServerId).map(OsSettingPlan::packages).orElse(List.of());
    }

    @Override
    protected OsInstallLedger ledger() {
        return ledger;
    }

    @Override
    protected String close(GuestServer server, ProvisioningHistory row, LinuxInstallCompletionRequest report,
                           LocalDateTime now) {
        InstallConfirmation disk = InstallConfirmation.matching(ledger.targetDiskOf(row), report.rootDisk());
        InstallConfirmation identity = InstallConfirmation.matching(server.getSystemUUID().toString(), report.systemUuid());
        ledger.closeSucceeded(row, new LinuxInstallLedger.LinuxCompletion(report.osId(), report.osVersion(),
                report.osPrettyName(), report.kernel(), report.hostname(), report.rootDisk(), disk,
                report.systemUuid(), identity), now);
        return "os=" + report.osPrettyName() + ", kernel=" + report.kernel() + ", disk=" + disk + ", identity=" + identity;
    }

    @Override
    protected void afterClosed(GuestServer server, ProvisioningHistory row) {
        installer.releaseAfterCompletion(server);
    }
}
