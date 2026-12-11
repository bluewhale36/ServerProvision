package com.example.serverprovision.execution.engine.rhel;

import com.example.serverprovision.execution.engine.osinstall.LinuxInstallReadinessResolver;
import com.example.serverprovision.execution.engine.osinstall.OsVolumeLocator;
import com.example.serverprovision.execution.installtree.enums.InstallMediaLayout;
import com.example.serverprovision.execution.installtree.service.InstallTreeManager;
import org.springframework.stereotype.Component;

/** RHEL 준비도 조립(E4-1-b-4-2). 조립 규칙은 {@link LinuxInstallReadinessResolver} 와 같고 RHEL 해석 · 트리 배치를 끼운다. */
@Component
public class RhelInstallReadinessResolver extends LinuxInstallReadinessResolver<RhelInstallTarget> {

    public RhelInstallReadinessResolver(RhelInstallationResolutionProvider provider, InstallTreeManager treeManager,
                                        OsVolumeLocator osVolumeLocator, RhelInstallTokenRegistry tokenRegistry) {
        super("rhel", provider::resolveFor, InstallMediaLayout.RHEL_TREE, treeManager, osVolumeLocator, tokenRegistry::baseUrl);
    }
}
