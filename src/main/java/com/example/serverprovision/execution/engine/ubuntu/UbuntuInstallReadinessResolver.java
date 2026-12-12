package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.osinstall.LinuxInstallReadinessResolver;
import com.example.serverprovision.execution.engine.osinstall.OsVolumeLocator;
import com.example.serverprovision.execution.installtree.enums.InstallMediaLayout;
import com.example.serverprovision.execution.installtree.service.InstallTreeManager;
import org.springframework.stereotype.Component;

/** Ubuntu 준비도 조립(E4-1-c-4). 조립 규칙은 RHEL 과 같은 {@link LinuxInstallReadinessResolver} 이고 Ubuntu 해석 · 매체 배치를 끼운다. */
@Component
public class UbuntuInstallReadinessResolver extends LinuxInstallReadinessResolver<UbuntuInstallTarget> {

    public UbuntuInstallReadinessResolver(UbuntuInstallationResolutionProvider provider, InstallTreeManager treeManager,
                                          OsVolumeLocator osVolumeLocator, UbuntuInstallTokenRegistry tokenRegistry) {
        super("ubuntu", provider::resolveFor, InstallMediaLayout.UBUNTU_LIVE_SERVER, treeManager, osVolumeLocator,
                tokenRegistry::baseUrl);
    }
}
