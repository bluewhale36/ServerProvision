package com.example.serverprovision.execution.engine.rhel;

import com.example.serverprovision.execution.engine.osinstall.LinuxInstallCompletionService;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingCloser;
import com.example.serverprovision.execution.engine.phase.PhaseCursorAdvancer;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import com.example.serverprovision.execution.service.GuestPrincipalLoader;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * RHEL 설치 완료 보고(E4-1-b-5)와 설치 프로그램 오류 보고(HF56). 행 닫기 · 뒷정리 · OS 설정 판정(E4-1-b-7) 규칙은 Ubuntu 와 같은
 * {@link LinuxInstallCompletionService} 다.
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

    /**
     * RHEL 은 추가 패키지를 {@code %packages --ignoremissing} 으로 실어 없는 이름이 설치를 멈추지 않는다. 그래서 오류 보고를 패키지 탓으로
     * 가리지 않는다. 패키지 관리자의 다른 실패 로그에 정의서 패키지 이름이 섞여 잘못 분류되는 것을 막는다(HF56 독립 검토).
     */
    @Override
    protected List<String> definitionPackagesOf(UUID guestServerId) {
        return List.of();
    }
}
