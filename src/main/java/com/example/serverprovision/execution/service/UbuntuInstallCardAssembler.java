package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallLedger;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallReadinessResolver;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallTarget;
import org.springframework.stereotype.Component;

/** 서버 상세 OS 설치 카드의 Ubuntu 내용. 조립 규칙은 {@link LinuxInstallCardAssembler} 다(RHEL E4-1-b-4-2 · b-5, Ubuntu E4-1-c-4 · c-5). */
@Component
public class UbuntuInstallCardAssembler extends LinuxInstallCardAssembler<UbuntuInstallTarget> {

    public UbuntuInstallCardAssembler(UbuntuInstallReadinessResolver resolver, UbuntuInstallLedger ledger) {
        super(resolver, ledger);
    }
}
