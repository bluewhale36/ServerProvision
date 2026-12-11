package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.engine.osinstall.InstallDiskSelection;
import com.example.serverprovision.execution.engine.osinstall.LinuxInstallLedger;
import com.example.serverprovision.execution.engine.osinstall.LinuxInstallReadinessResolver;
import com.example.serverprovision.execution.engine.osinstall.OsInstallOrigin;
import com.example.serverprovision.execution.entity.ProvisioningHistory;

import java.util.Optional;

/**
 * 서버 상세 OS 설치 카드의 트리 기반 리눅스 내용(RHEL E4-1-b-4-2, E4-1-c-4 에서 계열 공통으로 올림). 서빙 뒤에는 원장 meta 의 그때 값,
 * 서빙 전에는 지금 판정을 보인다. 완료 보고로 닫힌 행이면 첫 부팅이 보고한 결과도 싣는다. 계열마다 이 클래스를 상속한 빈 하나를 둔다.
 *
 * @param <T> 계열의 렌더 재료
 */
public abstract class LinuxInstallCardAssembler<T> implements OsInstallCardAssembler {

    private final LinuxInstallReadinessResolver<T> resolver;
    private final LinuxInstallLedger ledger;

    protected LinuxInstallCardAssembler(LinuxInstallReadinessResolver<T> resolver, LinuxInstallLedger ledger) {
        this.resolver = resolver;
        this.ledger = ledger;
    }

    /** 완료 보고로 닫힌 행의 설치 결과(E4-1-b-5, Ubuntu 는 E4-1-c-5). 완료 행이 아니면 empty. */
    private Optional<GuestServerDetailResponse.LinuxInstall.Result> resultOf(ProvisioningHistory completedRow) {
        return ledger.completionOf(completedRow).map(c -> new GuestServerDetailResponse.LinuxInstall.Result(c.osPrettyName(),
                c.kernel(), c.hostname(), c.installedRootDisk(), c.diskConfirmation(), c.reportedSystemUuid(),
                c.identityConfirmation()));
    }

    @Override
    public OsInstallOrigin origin() {
        return ledger.origin();
    }

    @Override
    public GuestServerDetailResponse.LinuxInstall assemble(Context context) {
        Optional<ProvisioningHistory> served = context.served();
        Optional<LinuxInstallReadinessResolver.Resolved<T>> resolved = resolver.resolve(context.guestServerId());
        String osLabel = context.latest().map(ledger::releaseOf)
                .or(() -> resolved.flatMap(r -> r.resolution().ready()).map(ready -> ready.media().osLabel()))
                .orElse(null);
        Optional<InstallDiskSelection.Selection> planned = served.isPresent() ? Optional.empty()
                : resolved.map(LinuxInstallReadinessResolver.Resolved::disk);
        String disk = served.map(ledger::targetDiskOf)
                .or(() -> planned.flatMap(selection -> selection instanceof InstallDiskSelection.Selection.Confident confident
                        ? Optional.of(confident.disk().byIdName()) : Optional.empty()))
                .orElse(null);
        String diskNote = planned.flatMap(selection -> selection instanceof InstallDiskSelection.Selection.Deferred deferred
                ? Optional.of(deferred.note()) : Optional.empty()).orElse(null);
        GuestServerDetailResponse.LinuxInstall.Result result = context.completed().flatMap(this::resultOf).orElse(null);
        return new GuestServerDetailResponse.LinuxInstall(osLabel, disk, diskNote, result);
    }
}
