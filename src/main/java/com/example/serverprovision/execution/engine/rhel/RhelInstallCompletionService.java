package com.example.serverprovision.execution.engine.rhel;

import com.example.serverprovision.execution.engine.osinstall.LinuxInstallCompletionService;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingCloser;
import com.example.serverprovision.execution.engine.phase.PhaseCursorAdvancer;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.GuestPrincipalLoader;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * RHEL 설치 완료 보고(E4-1-b-5). 행 닫기 · 뒷정리 · OS 설정 판정(E4-1-b-7) 규칙은 Ubuntu 와 같은 {@link LinuxInstallCompletionService} 다.
 */
@Service
public class RhelInstallCompletionService extends LinuxInstallCompletionService {

    public RhelInstallCompletionService(GuestPrincipalLoader guestPrincipalLoader,
                                        ProvisioningProgressRepository progressRepository,
                                        PhaseCursorAdvancer cursorAdvancer, ApplicationEventPublisher eventPublisher,
                                        RhelInstallLedger ledger, RhelInstaller installer, OsSettingCloser osSettingCloser,
                                        RhelInstallationResolutionProvider provider) {
        super(guestPrincipalLoader, progressRepository, cursorAdvancer, eventPublisher, ledger, installer, osSettingCloser,
                provider::osSettingFor);
    }
}
