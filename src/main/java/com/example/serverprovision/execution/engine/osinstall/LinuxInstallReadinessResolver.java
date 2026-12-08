package com.example.serverprovision.execution.engine.osinstall;

import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.installtree.enums.InstallMediaLayout;
import com.example.serverprovision.execution.installtree.enums.TreeFailureReason;
import com.example.serverprovision.execution.installtree.service.InstallTreeManager;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 트리 기반 리눅스 설치 준비도의 재료를 모은다(E4-1-b-4-2, E4-1-c-4 에서 계열 공통으로 올림). 정의서 해석, PXE 서버 주소, 설치 트리
 * 사전 점검, 대상 디스크를 모아 {@link LinuxInstallReadiness} 로 판정한다. 설치기(게이트 · 서빙)와 서버 상세 카드가 같은 조립을 써서
 * "화면은 준비됐다는데 게이트가 막는다" 는 어긋남이 없다. 계열마다 이 클래스를 상속한 빈 하나를 둔다.
 *
 * @param <T> 계열의 렌더 재료(RHEL {@code RhelInstallTarget}, Ubuntu {@code UbuntuInstallTarget})
 */
public class LinuxInstallReadinessResolver<T> {

    private final String family;
    private final Function<UUID, Optional<InstallResolution<T>>> provider;
    private final InstallMediaLayout layout;
    private final InstallTreeManager treeManager;
    private final OsVolumeLocator osVolumeLocator;
    private final Supplier<String> baseUrl;

    protected LinuxInstallReadinessResolver(String family, Function<UUID, Optional<InstallResolution<T>>> provider,
                                            InstallMediaLayout layout, InstallTreeManager treeManager,
                                            OsVolumeLocator osVolumeLocator, Supplier<String> baseUrl) {
        this.family = family;
        this.provider = provider;
        this.layout = layout;
        this.treeManager = treeManager;
        this.osVolumeLocator = osVolumeLocator;
        this.baseUrl = baseUrl;
    }

    /** 한 게스트의 판정 결과. */
    public record Resolved<T>(InstallResolution<T> resolution, PhaseReadiness readiness, InstallDiskSelection.Selection disk) {
    }

    /** 활성 정의서의 OS 설치 단계가 이 계열인가. 판정 없이 해석만 본다(설치기 선택용). */
    public boolean claims(UUID guestServerId) {
        return provider.apply(guestServerId).isPresent();
    }

    /** empty = 창 밖(활성 할당 없음 · OS 설치 단계 없음 · 이 계열 정의서 아님). */
    public Optional<Resolved<T>> resolve(UUID guestServerId) {
        return provider.apply(guestServerId).map(resolution -> {
            Optional<TreeFailureReason> treeProblem = resolution.ready()
                    .flatMap(ready -> treeManager.inspect(ready.media().isoId(), layout));
            InstallDiskSelection.Selection disk = InstallDiskSelection.judge(osVolumeLocator.locate(guestServerId));
            PhaseReadiness readiness = LinuxInstallReadiness.judge(family, resolution, !baseUrl.get().isEmpty(), treeProblem, disk);
            return new Resolved<>(resolution, readiness, disk);
        });
    }

    public PhaseReadiness readiness(UUID guestServerId) {
        return resolve(guestServerId).map(Resolved::readiness).orElseGet(PhaseReadiness::ready);
    }
}
