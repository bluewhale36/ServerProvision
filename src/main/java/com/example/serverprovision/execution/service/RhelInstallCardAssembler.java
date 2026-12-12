package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.engine.rhel.RhelInstallLedger;
import com.example.serverprovision.execution.engine.rhel.RhelInstallReadinessResolver;
import com.example.serverprovision.execution.engine.rhel.RhelInstallTarget;
import org.springframework.stereotype.Component;

/** 서버 상세 OS 설치 카드의 RHEL 내용. 조립 규칙은 {@link LinuxInstallCardAssembler} 다(RHEL E4-1-b-4-2 · b-5, Ubuntu E4-1-c-4 · c-5). */
@Component
public class RhelInstallCardAssembler extends LinuxInstallCardAssembler<RhelInstallTarget> {

    public RhelInstallCardAssembler(RhelInstallReadinessResolver resolver, RhelInstallLedger ledger) {
        super(resolver, ledger);
    }
}
