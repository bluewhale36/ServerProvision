package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.osinstall.LinuxInstallCompletionService;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingCloser;
import com.example.serverprovision.execution.engine.phase.PhaseCursorAdvancer;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.GuestPrincipalLoader;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Ubuntu 설치 완료 보고와 설치 오류 보고(E4-1-c-5). 행 닫기 · 대조 · 뒷정리 규칙은 RHEL 과 같은 {@link LinuxInstallCompletionService} 다.
 * 정의서에 OS 설정이 있으면 같은 보고의 관측값으로 그 phase 도 닫는다(E4-1-c-6).
 */
@Service
public class UbuntuInstallCompletionService extends LinuxInstallCompletionService {

    public UbuntuInstallCompletionService(GuestPrincipalLoader guestPrincipalLoader,
                                          ProvisioningProgressRepository progressRepository,
                                          PhaseCursorAdvancer cursorAdvancer, ApplicationEventPublisher eventPublisher,
                                          UbuntuInstallLedger ledger, UbuntuInstaller installer, OsSettingCloser osSettingCloser,
                                          UbuntuInstallationResolutionProvider provider) {
        super(guestPrincipalLoader, progressRepository, cursorAdvancer, eventPublisher, ledger, installer, osSettingCloser,
                provider::osSettingFor);
    }
}
