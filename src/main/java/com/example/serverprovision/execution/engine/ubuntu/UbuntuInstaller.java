package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.osinstall.InstallDisk;
import com.example.serverprovision.execution.engine.osinstall.InstallMedia;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.execution.engine.osinstall.LinuxTreeInstaller;
import com.example.serverprovision.execution.engine.ubuntu.autoinstall.AutoinstallDocument;
import com.example.serverprovision.execution.engine.ubuntu.autoinstall.AutoinstallRuntime;
import com.example.serverprovision.execution.engine.ubuntu.autoinstall.UbuntuAutoinstallRenderer;
import com.example.serverprovision.execution.engine.ubuntu.config.UbuntuInstallProperties;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.installtree.enums.InstallMediaLayout;
import com.example.serverprovision.execution.installtree.service.InstallTreeManager;
import com.example.serverprovision.execution.installtree.vo.InstallTree;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Ubuntu Server(22.04 · 24.04) autoinstall 설치를 맡는 OS 설치 계열 설치기다(E4-1-c-4). 트리 확보 · 서빙 · 착수 · 뒷정리 흐름은
 * RHEL 과 같은 {@link LinuxTreeInstaller} 이고, 여기는 Ubuntu 매체 배치 · autoinstall 렌더 · casper 체인만 채운다.
 * seed 에는 첫 부팅 완료 보고 유닛과 설치 오류 보고(error-commands)를 함께 싣는다(E4-1-c-5).
 */
@Component
public class UbuntuInstaller extends LinuxTreeInstaller<UbuntuInstallTarget, UbuntuServing> {

    /** cloud-init 이 재설치를 새 실행으로 보도록 instance-id 를 토큰마다 새로 만든다(plan D4). */
    static final String INSTANCE_ID_PREFIX = "spv-";
    /** 첫 부팅 완료 보고 창구(E4-1-c-5, {@code UbuntuInstallReportRestController}). */
    public static final String REPORT_PATH = "/api/pxe/v1/agent/ubuntu/complete";
    /** 설치 프로그램 오류 보고 창구(E4-1-c-5). */
    public static final String ERROR_REPORT_PATH = "/api/pxe/v1/agent/ubuntu/install-failed";

    private final UbuntuInstallTokenRegistry tokenRegistry;
    private final UbuntuInstallProperties properties;

    public UbuntuInstaller(UbuntuInstallReadinessResolver resolver, InstallTreeManager treeManager, UbuntuInstallLedger ledger,
                           UbuntuInstallTimeoutPolicy timeoutPolicy, UbuntuInstallTokenRegistry tokenRegistry,
                           UbuntuInstallProperties properties, GuestServerDetailRepository detailRepository) {
        super(resolver, treeManager, ledger, tokenRegistry, timeoutPolicy, detailRepository);
        this.tokenRegistry = tokenRegistry;
        this.properties = properties;
    }

    @Override
    protected InstallMediaLayout layout() {
        return InstallMediaLayout.UBUNTU_LIVE_SERVER;
    }

    @Override
    protected UbuntuServing render(GuestServer server, UUID token, InstallResolution.Ready<UbuntuInstallTarget> ready,
                                   InstallTree tree, InstallDisk disk) {
        AutoinstallDocument seed = UbuntuAutoinstallRenderer.render(ready.target(),
                new AutoinstallRuntime(disk, properties.mirrorUrl(), INSTANCE_ID_PREFIX + token,
                        firstBootReportOf(server, REPORT_PATH), agentUrl(ERROR_REPORT_PATH)));
        return new UbuntuServing(seed, tree, ready.media(), disk);
    }

    @Override
    protected String chainScript(UUID token, UbuntuServing serving, String reentryUrl) {
        InstallMedia media = serving.media();
        return UbuntuInstallChainload.script(tokenRegistry.treeUrlOf(token), tokenRegistry.isoUrlOf(token),
                tokenRegistry.seedUrlOf(token), media.osLabel(), media.isoId(), reentryUrl);
    }

    /** 설치 프로그램이 받을 seed. 그 토큰의 게스트가 설치 중(열린 행)일 때만 낸다. */
    public Optional<AutoinstallDocument> seedWhileInstalling(UUID token) {
        return servingWhileInstalling(token).map(UbuntuServing::seed);
    }
}
