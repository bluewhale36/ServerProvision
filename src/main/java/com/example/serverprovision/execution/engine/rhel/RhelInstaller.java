package com.example.serverprovision.execution.engine.rhel;

import com.example.serverprovision.execution.engine.osinstall.InstallDisk;
import com.example.serverprovision.execution.engine.osinstall.InstallMedia;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.execution.engine.osinstall.LinuxTreeInstaller;
import com.example.serverprovision.execution.engine.rhel.kickstart.KickstartDocument;
import com.example.serverprovision.execution.engine.rhel.kickstart.KickstartRenderer;
import com.example.serverprovision.execution.engine.rhel.kickstart.KickstartRuntime;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.installtree.enums.InstallMediaLayout;
import com.example.serverprovision.execution.installtree.service.InstallTreeManager;
import com.example.serverprovision.execution.installtree.vo.InstallTree;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * RHEL 계열(Rocky 8 · 9 · 10) kickstart 설치를 맡는 OS 설치 계열 설치기다(E4-1-b-4-2). 트리 확보 · 서빙 · 착수 · 뒷정리 흐름은
 * {@link LinuxTreeInstaller} 가 맡고(E4-1-c-4 에서 올림), 여기는 RHEL 트리 배치 · kickstart 렌더 · RHEL 체인만 채운다.
 * kickstart 끝에는 첫 부팅 완료 보고 유닛을 싣고, 보고가 행을 닫으면 같은 뒷정리를 한다(E4-1-b-5).
 */
@Component
public class RhelInstaller extends LinuxTreeInstaller<RhelInstallTarget, RhelServing> {

    static final String TARGET_MISSING_WIRE = "rhel install target missing (no active assignment)";
    static final String DISK_NOT_CONFIDENT_WIRE = LinuxTreeInstaller.DISK_NOT_CONFIDENT_WIRE;
    /** 첫 부팅 완료 보고 창구(E4-1-b-5, {@code RhelInstallReportRestController}). */
    public static final String REPORT_PATH = "/api/pxe/v1/agent/rhel/complete";
    /** 설치 프로그램 오류 보고 창구(HF56, kickstart {@code %onerror}). */
    public static final String ERROR_REPORT_PATH = "/api/pxe/v1/agent/rhel/install-failed";

    private final RhelInstallTokenRegistry tokenRegistry;

    public RhelInstaller(RhelInstallReadinessResolver resolver, InstallTreeManager treeManager, RhelInstallLedger ledger,
                         RhelInstallTimeoutPolicy timeoutPolicy, RhelInstallTokenRegistry tokenRegistry,
                         GuestServerDetailRepository detailRepository) {
        super(resolver, treeManager, ledger, tokenRegistry, timeoutPolicy, detailRepository);
        this.tokenRegistry = tokenRegistry;
    }

    @Override
    protected InstallMediaLayout layout() {
        return InstallMediaLayout.RHEL_TREE;
    }

    @Override
    protected String targetMissingWire() {
        return TARGET_MISSING_WIRE;
    }

    /** kickstart 의 url 이 자기 토큰 경로를 품는다. 비밀번호 해시가 든 kickstart 는 토큰 발급 때 한 번 렌더해 둔다(D-6). */
    @Override
    protected RhelServing render(GuestServer server, UUID token, InstallResolution.Ready<RhelInstallTarget> ready,
                                 InstallTree tree, InstallDisk disk) {
        String treeUrl = tokenRegistry.treeUrlOf(token);
        KickstartDocument kickstart = KickstartRenderer.render(ready.target(),
                new KickstartRuntime(treeUrl, disk, firstBootReportOf(server, REPORT_PATH), agentUrl(ERROR_REPORT_PATH)));
        return new RhelServing(kickstart, tree, ready.media(), disk);
    }

    @Override
    protected String chainScript(UUID token, RhelServing serving, String reentryUrl) {
        InstallMedia media = serving.media();
        return RhelInstallChainload.script(tokenRegistry.treeUrlOf(token), tokenRegistry.kickstartUrlOf(token),
                media.osLabel(), media.isoId(), reentryUrl);
    }

    /** 설치 프로그램이 받을 kickstart. 그 토큰의 게스트가 설치 중(열린 행)일 때만 낸다. */
    public Optional<KickstartDocument> kickstartWhileInstalling(UUID token) {
        return servingWhileInstalling(token).map(RhelServing::kickstart);
    }
}
