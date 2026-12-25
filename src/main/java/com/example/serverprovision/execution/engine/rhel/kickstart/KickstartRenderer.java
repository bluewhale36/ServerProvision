package com.example.serverprovision.execution.engine.rhel.kickstart;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReport;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReportAssets;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReportLayout;
import com.example.serverprovision.execution.engine.osinstall.firstboot.InstallerLogSource;
import com.example.serverprovision.execution.engine.osinstall.InstallDisk;
import com.example.serverprovision.execution.engine.osinstall.InstallToken;

import com.example.serverprovision.execution.engine.osinstall.InstallPartition;
import com.example.serverprovision.execution.engine.osinstall.InstallUser;
import com.example.serverprovision.execution.engine.rhel.RhelInstallTarget;

import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan;
import com.example.serverprovision.execution.engine.osinstall.ossetting.UserScript;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * 정의서 목표와 실행 재료로 kickstart 를 만든다(E4-1-b-3). 같은 입력이면 같은 출력이다. Rocky 메이저 차이는 {@code RhelRelease} 의
 * 능력 메서드로만 가른다(지금 차이 = {@code #version} 표식 · Rocky 10 의 {@code rootpw --allow-ssh}). 차이가 늘어 절 단위로
 * 갈라지면 그때 메이저별로 나눈다(plan D-1).
 */
public final class KickstartRenderer {

    /** 서비스 지시 {@code %post} 의 로그. 사용자 스크립트 로그({@code /root/spv-script-N.log})와 같은 자리다. */
    static final String SERVICE_LOG = "/root/spv-services.log";
    private static final Base64.Encoder BASE64 = Base64.getMimeEncoder(76, "\n".getBytes(StandardCharsets.US_ASCII));

    private KickstartRenderer() {
    }

    public static KickstartDocument render(RhelInstallTarget target, KickstartRuntime runtime) {
        List<String> lines = new ArrayList<>();
        header(lines, target);
        source(lines, runtime);
        locale(lines, target);
        storage(lines, target, runtime.disk());
        auth(lines, target);
        target.osSetting().ifPresent(plan -> osSettingCommands(lines, plan));
        lines.add("reboot");
        lines.add("");
        packages(lines, target);
        lines.add("");
        kdump(lines, target);
        lines.add("");
        target.osSetting().ifPresent(plan -> serviceScript(lines, plan));
        target.osSetting().ifPresent(plan -> userScripts(lines, plan));
        installerErrorReport(lines, runtime);
        firstBootReport(lines, runtime.report(), target.osSetting());
        return new KickstartDocument(String.join("\n", lines) + "\n");
    }

    private static void header(List<String> lines, RhelInstallTarget target) {
        lines.add("#version=RHEL" + target.release().major());
    }

    private static void source(List<String> lines, KickstartRuntime runtime) {
        lines.add("url --url=" + InstallToken.check(runtime.installSourceUrl()));
        lines.add("text");
    }

    /** 정의서에 항목이 없는 언어 · 키보드는 사내 표준(docs/pxe-server-install.md)과 설치 프로그램 기본을 따른다. */
    private static void locale(List<String> lines, RhelInstallTarget target) {
        lines.add("lang en_US.UTF-8");
        lines.add("keyboard --xlayouts='us'");
        lines.add("network --bootproto=dhcp --activate");
        lines.add("firstboot --disable");
        lines.add("timezone " + InstallToken.check(target.timezone()) + (target.utc() ? " --utc" : ""));
    }

    private static void storage(List<String> lines, RhelInstallTarget target, InstallDisk disk) {
        String drive = disk.byIdPath();
        lines.add("ignoredisk --only-use=" + drive);
        lines.add("zerombr");
        lines.add("clearpart --all --initlabel --drives=" + drive);
        for (InstallPartition partition : target.partitions()) {
            lines.add("part " + InstallToken.check(partition.mountPoint())
                    + " --fstype=" + InstallToken.check(partition.fsType())
                    + " --size=" + partition.sizeMiB()
                    + (partition.grow() ? " --grow" : "")
                    + " --ondisk=" + drive);
        }
        lines.add("bootloader");
    }

    /** root 가 없으면 잠근다(이때 root SSH 허용은 뜻이 없다). 플래그는 지원하는 메이저에서만 싣는다. 사용자는 늘 비밀번호가 있다(HF54). */
    private static void auth(List<String> lines, RhelInstallTarget target) {
        lines.add(target.rootCrypt()
                .map(crypt -> "rootpw --iscrypted"
                        + (target.allowSshRoot() && target.release().supportsRootSshFlag() ? " --allow-ssh" : "")
                        + " " + InstallToken.check(crypt))
                .orElse("rootpw --lock"));
        for (InstallUser user : target.users()) {
            lines.add("user --name=" + InstallToken.check(user.name())
                    + (user.sudoer() ? " --groups=wheel" : "")
                    + " --iscrypted --password=" + InstallToken.check(user.crypt()));
        }
    }

    /**
     * OS 설정의 명령 절(E4-1-b-7). 서비스 지시는 여기 {@code services} 로 싣지 않는다(HF55). 설치 프로그램은 없는 유닛을 켜지 못하면 설치를
     * 세우고 사람 입력을 기다리며, firewall 명령이 없으면 방화벽 기본 설정이 firewalld 끄기를 덮는다. 서비스는 {@link #serviceScript} 가 맡는다.
     */
    private static void osSettingCommands(List<String> lines, OsSettingPlan plan) {
        plan.selinux().ifPresent(mode -> lines.add(mode.kickstartCommand()));
    }

    /**
     * 서비스 지시를 설치 뒤 단계에서 실행한다(HF55). {@code %post} 는 설치 프로그램의 설정 단계가 끝난 뒤 돌아 방화벽 기본 설정에 덮이지 않고,
     * {@code --erroronfail} 이 없으며 줄마다 {@code || true} 라 없는 이름이 설치를 멈추지 않는다. 결과는 첫 부팅 관측이 판정한다(Ubuntu 와 같다).
     */
    private static void serviceScript(List<String> lines, OsSettingPlan plan) {
        List<String> commands = plan.serviceCommands();
        if (commands.isEmpty()) {
            return;
        }
        lines.add("%post --log=" + SERVICE_LOG);
        lines.addAll(commands);
        lines.add("%end");
        lines.add("");
    }

    /**
     * 환경 코드는 '^' 를 품은 채 저장돼 있어 '@' 만 붙인다(@^server-product-environment). 추가 패키지가 있을 때만
     * {@code --ignoremissing} 을 붙인다. 없는 패키지는 설치를 멈추지 않고 첫 부팅 관측에서 실패로 잡는다(E4-1-b-7).
     */
    private static void packages(List<String> lines, RhelInstallTarget target) {
        List<String> extra = target.osSetting().map(OsSettingPlan::packages).orElse(List.of());
        lines.add(extra.isEmpty() ? "%packages" : "%packages --ignoremissing");
        lines.add("@" + InstallToken.check(target.environmentCode()));
        target.groupCodes().forEach(code -> lines.add("@" + InstallToken.check(code)));
        extra.forEach(name -> lines.add(InstallToken.check(name)));
        lines.add("%end");
    }

    /**
     * 사용자 스크립트를 순서대로 하나씩 {@code %post} 로 싣는다(E4-1-b-7). 내용은 base64 로 실어 어떤 줄이 있어도 kickstart 가
     * 깨지지 않게 하고, 종료 코드를 파일로 남겨 첫 부팅 보고가 읽는다. 실패해도 설치를 멈추지 않도록 {@code --erroronfail} 을 붙이지 않는다.
     */
    private static void userScripts(List<String> lines, OsSettingPlan plan) {
        for (int i = 0; i < plan.scripts().size(); i++) {
            int no = i + 1;
            String script = FirstBootReportLayout.scriptPathOf(no);
            lines.add("%post --log=" + UserScript.logPathOf(no));
            // 폴더마다 모드를 준다(mkdir -p -m 은 마지막 폴더만 0700). umask 는 사용자 스크립트로 물려지므로 바꾸지 않는다(CP5 F-4).
            lines.add("install -d -m " + FirstBootReportLayout.SPV_DIR_MODE + " " + FirstBootReportLayout.SPV_DIR + " "
                    + FirstBootReportLayout.SCRIPT_DIR);
            lines.add("base64 -d > " + script + " <<'" + FirstBootReportAssets.HEREDOC_END + "'");
            lines.add(BASE64.encodeToString(plan.scripts().get(i).content().getBytes(StandardCharsets.UTF_8)));
            lines.add(FirstBootReportAssets.HEREDOC_END);
            lines.add("cd /root");
            lines.add("/bin/bash " + script);
            lines.add("echo $? > " + FirstBootReportLayout.exitCodePathOf(no));
            lines.add("%end");
            lines.add("");
        }
    }

    /** 커널 예약은 애드온이 맡는다(bootloader 에 crashkernel 을 따로 두지 않는다). */
    private static void kdump(List<String> lines, RhelInstallTarget target) {
        lines.add(target.kdump()
                ? "%addon com_redhat_kdump --enable --reserve-mb='auto'"
                : "%addon com_redhat_kdump --disable");
        lines.add("%end");
    }

    /**
     * 설치 프로그램이 오류로 멈추면 로그 끝을 서버에 한 번 보낸다(HF56). 시한을 기다리지 않고 실패로 닫히게 하려는 것이다. 스크립트는 늘 0 으로
     * 끝난다. {@code %onerror} 는 내부 예외(traceback) 때도 돌고, 무입력 부팅 줄(HF62)에서는 필수 항목이 비었을 때도 돈다. {@code %traceback} 은 RHEL 9 이상의 kickstart 검사기가 사용 중단으로
     * 거절해 싣지 않는다(HF56 CP5 D-1).
     */
    private static void installerErrorReport(List<String> lines, KickstartRuntime runtime) {
        lines.add("%onerror");
        heredoc(lines, InstallerLogSource.SCRIPT_PATH, FirstBootReportAssets.installFailedScript());
        lines.add(InstallerLogSource.ANACONDA.invocation(runtime.errorReportUrl(), runtime.report().guestToken().value()));
        lines.add("%end");
        lines.add("");
    }

    /**
     * 첫 부팅 완료 보고 유닛을 심는다(E4-1-b-5). 앞 절이 끝난 뒤라 맨 끝에 둔다. 유닛을 못 심으면 보고 없이 재부팅하므로
     * {@code --erroronfail} 로 설치를 세운다. heredoc 구분자를 따옴표로 감싸 셸이 원문을 펼치지 않는다.
     */
    private static void firstBootReport(List<String> lines, FirstBootReport report, Optional<OsSettingPlan> osSetting) {
        lines.add("%post --log=/root/spv-post.log --erroronfail");
        lines.add("mkdir -p " + String.join(" ", FirstBootReportLayout.parentDirectories()));
        // 앞의 사용자 스크립트 블록이나 스크립트가 /etc/spv 를 먼저 만들었어도 토큰을 쓰기 전에 0700 으로 맞춘다(CP5 F-4).
        lines.add("mkdir -p " + FirstBootReportLayout.SPV_DIR);
        lines.add("chmod " + FirstBootReportLayout.SPV_DIR_MODE + " " + FirstBootReportLayout.SPV_DIR);
        lines.add("umask 077");
        List<FirstBootReportLayout.PlacedFile> files = FirstBootReportLayout.files(report, osSetting);
        files.forEach(file -> heredoc(lines, file.path(), file.content()));
        files.forEach(file -> lines.add("chmod " + file.mode() + " " + file.path()));
        lines.add(FirstBootReportLayout.BANNER_COMMAND);
        lines.add("if command -v restorecon > /dev/null 2>&1; then restorecon -F -R "
                + String.join(" ", FirstBootReportLayout.labeledPaths()) + "; fi");
        lines.add(FirstBootReportLayout.ENABLE_COMMAND);
        lines.add("%end");
    }

    private static void heredoc(List<String> lines, String path, String body) {
        lines.add("cat > " + path + " <<'" + FirstBootReportAssets.HEREDOC_END + "'");
        lines.add(body);
        lines.add(FirstBootReportAssets.HEREDOC_END);
    }
}
