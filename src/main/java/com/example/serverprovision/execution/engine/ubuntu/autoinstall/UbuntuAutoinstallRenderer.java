package com.example.serverprovision.execution.engine.ubuntu.autoinstall;

import com.example.serverprovision.execution.engine.osinstall.InstallDisk;
import com.example.serverprovision.execution.engine.osinstall.InstallPartition;
import com.example.serverprovision.execution.engine.osinstall.InstallToken;
import com.example.serverprovision.execution.engine.osinstall.InstallUser;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallTarget;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReport;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReportAssets;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReportLayout;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan;
import com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceIntent;
import com.example.serverprovision.execution.engine.osinstall.ossetting.UserScript;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 정의서 목표와 실행 재료로 cloud-init NoCloud 의 user-data · meta-data 를 만든다(E4-1-c-3). 같은 입력이면 같은 출력이다.
 * YAML 따옴표와 이스케이프는 SnakeYAML 이 맡고, 셸 명령에 끼우는 값은 {@link InstallToken} 으로 한 번 더 검사한다.
 * 22.04 와 24.04 는 NoCloud user-data 모양이 같아 판별로 가르지 않는다(plan D9).
 */
public final class UbuntuAutoinstallRenderer {

    /** storage 설정의 디스크 자리. early-commands 가 by-id 를 실제 장치로 풀어 이 글자를 바꾼다(plan D4). */
    public static final String DISK_PLACEHOLDER = "__SPV_OS_DISK__";
    /** 비밀번호 없는 identity 사용자를 잠그는 shadow 값(plan Q23, RHEL 의 잠금과 같은 결과). */
    static final String LOCKED_PASSWORD = "!";
    private static final String DISK_ID = "disk-os";
    /** curtin 이 설치 대상 시스템을 붙인 자리 — 설치 프로그램 쪽에서 쓰는 경로의 앞부분. */
    private static final String TARGET = "/target";
    private static final String EFI_MOUNT = "/boot/efi";
    private static final long BYTES_PER_MIB = 1_048_576L;

    private UbuntuAutoinstallRenderer() {
    }

    public static AutoinstallDocument render(UbuntuInstallTarget target, AutoinstallRuntime runtime) {
        Map<String, Object> autoinstall = new LinkedHashMap<>();
        autoinstall.put("version", 1);
        autoinstall.put("refresh-installer", map("update", false));
        autoinstall.put("interactive-sections", List.of());
        autoinstall.put("locale", "en_US.UTF-8");
        autoinstall.put("keyboard", map("layout", "us"));
        autoinstall.put("timezone", InstallToken.check(target.timezone()));
        autoinstall.put("apt", apt(runtime.mirrorUrl()));
        autoinstall.put("updates", "security");
        autoinstall.put("identity", identity(target));
        autoinstall.put("ssh", ssh(target));
        autoinstall.put("storage", storage(target.partitions()));
        target.osSetting().map(OsSettingPlan::packages).filter(p -> !p.isEmpty())
                .ifPresent(packages -> autoinstall.put("packages", packages.stream().map(InstallToken::check).toList()));
        autoinstall.put("early-commands", List.of(resolveDisk(runtime.disk())));
        autoinstall.put("late-commands", lateCommands(target, runtime.report()));
        autoinstall.put("error-commands", List.of(errorReport(runtime)));
        autoinstall.put("shutdown", "reboot");
        return new AutoinstallDocument("#cloud-config\n" + yaml(map("autoinstall", autoinstall)),
                yaml(map("instance-id", InstallToken.check(runtime.instanceId()))));
    }

    /** geoip 를 끄고 미러를 적어 설치마다 같은 미러를 쓴다(토론 Q14). */
    private static Map<String, Object> apt(String mirrorUrl) {
        Map<String, Object> primary = new LinkedHashMap<>();
        primary.put("arches", List.of("amd64"));
        primary.put("uri", InstallToken.check(mirrorUrl));
        Map<String, Object> apt = new LinkedHashMap<>();
        apt.put("geoip", false);
        apt.put("primary", List.of(primary));
        return apt;
    }

    private static Map<String, Object> identity(UbuntuInstallTarget target) {
        InstallUser user = target.identity();
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("hostname", InstallToken.check(target.hostname()));
        identity.put("username", InstallToken.check(user.name()));
        identity.put("password", user.crypt().map(InstallToken::check).orElse(LOCKED_PASSWORD));
        return identity;
    }

    private static Map<String, Object> ssh(UbuntuInstallTarget target) {
        Map<String, Object> ssh = new LinkedHashMap<>();
        ssh.put("install-server", target.installSshServer());
        ssh.put("allow-pw", target.sshPasswordLogin());
        return ssh;
    }

    /** swap 파티션을 정의서가 두므로 swap 파일은 만들지 않는다(size 0). grow 파티션은 맨 뒤로 보내 남은 공간을 받는다. */
    private static Map<String, Object> storage(List<InstallPartition> partitions) {
        List<Object> config = new ArrayList<>();
        config.add(disk());
        List<InstallPartition> ordered = partitions.stream()
                .sorted(Comparator.comparing(InstallPartition::grow)).toList();
        for (int i = 0; i < ordered.size(); i++) {
            config.addAll(partitionActions(ordered.get(i), i + 1));
        }
        Map<String, Object> storage = new LinkedHashMap<>();
        storage.put("swap", map("size", 0));
        storage.put("config", config);
        return storage;
    }

    private static Map<String, Object> disk() {
        Map<String, Object> disk = new LinkedHashMap<>();
        disk.put("type", "disk");
        disk.put("id", DISK_ID);
        disk.put("path", DISK_PLACEHOLDER);
        disk.put("ptable", "gpt");
        disk.put("wipe", "superblock-recursive");
        disk.put("preserve", false);
        return disk;
    }

    /** 파티션 하나 = partition · format · mount 세 동작. ESP 는 UEFI 부트로더 자리라 boot 플래그와 grub_device 를 단다. */
    private static List<Object> partitionActions(InstallPartition partition, int number) {
        Map<String, Object> part = new LinkedHashMap<>();
        part.put("type", "partition");
        part.put("id", "part-" + number);
        part.put("device", DISK_ID);
        part.put("number", number);
        part.put("size", partition.grow() ? -1 : partition.sizeMiB() * BYTES_PER_MIB);
        if (EFI_MOUNT.equals(partition.mountPoint())) {
            part.put("flag", "boot");
            part.put("grub_device", true);
        }
        part.put("preserve", false);
        Map<String, Object> format = new LinkedHashMap<>();
        format.put("type", "format");
        format.put("id", "format-" + number);
        format.put("volume", "part-" + number);
        format.put("fstype", InstallToken.check(partition.fsType()));
        format.put("preserve", false);
        Map<String, Object> mount = new LinkedHashMap<>();
        mount.put("type", "mount");
        mount.put("id", "mount-" + number);
        mount.put("device", "format-" + number);
        mount.put("path", "swap".equals(partition.fsType()) ? "" : InstallToken.check(partition.mountPoint()));
        return List.of(part, format, mount);
    }

    /** 장치가 없으면 명령이 0 이 아닌 코드로 끝나 설치가 디스크를 건드리기 전에 멈춘다. */
    private static String resolveDisk(InstallDisk disk) {
        return "sh -c 'd=$(readlink -f /dev/" + disk.byIdPath() + ") && [ -b \"$d\" ] && sed -i \"s#"
                + DISK_PLACEHOLDER + "#$d#\" /autoinstall.yaml'";
    }

    private static List<String> lateCommands(UbuntuInstallTarget target, FirstBootReport report) {
        List<String> commands = new ArrayList<>();
        if (!target.identity().sudoer()) {
            // 판에 따라 identity 사용자를 첫 부팅 때 만들 수 있어 실패해도 설치를 세우지 않는다(CP5 O-1, 실기 확인 T3).
            commands.add(inTarget("sh -c 'deluser " + InstallToken.check(target.identity().name()) + " sudo || true'"));
        }
        for (InstallUser user : target.additionalUsers()) {
            commands.addAll(addUser(user));
        }
        if (!target.utc()) {
            commands.add("sh -c 'printf \"0.0 0 0.0\\n0\\nLOCAL\\n\" > /target/etc/adjtime'");
        }
        target.osSetting().ifPresent(plan -> commands.addAll(osSetting(plan)));
        commands.addAll(firstBootReport(report, target.osSetting()));
        return commands;
    }

    /**
     * OS 설정의 서비스 지시와 사용자 스크립트(E4-1-c-6). 없는 서비스 · 실패한 스크립트가 설치를 멈추지 않게 하고 첫 부팅 관측으로
     * 판정한다(RHEL 이 없는 패키지를 넘기고 관측으로 잡는 것과 같은 방식). 스크립트 순서 · 로그 · 종료 코드 파일은 RHEL 과 같다.
     */
    private static List<String> osSetting(OsSettingPlan plan) {
        List<String> commands = new ArrayList<>();
        plan.serviceNames(ServiceIntent.ENABLE).forEach(name -> commands.add(inTarget("sh -c 'systemctl enable " + InstallToken.check(name) + " || true'")));
        plan.serviceNames(ServiceIntent.DISABLE).forEach(name -> commands.add(inTarget("sh -c 'systemctl disable " + InstallToken.check(name) + " || true'")));
        if (plan.scripts().isEmpty()) {
            return commands;
        }
        String mode = FirstBootReportLayout.SPV_DIR_MODE;
        commands.add("sh -c 'mkdir -p " + TARGET + FirstBootReportLayout.SCRIPT_DIR + " && chmod " + mode + " "
                + TARGET + FirstBootReportLayout.SPV_DIR + " " + TARGET + FirstBootReportLayout.SCRIPT_DIR + "'");
        for (int no = 1; no <= plan.scripts().size(); no++) {
            String script = FirstBootReportLayout.scriptPathOf(no);
            commands.add("sh -c 'echo " + base64(plan.scripts().get(no - 1).content()) + " | base64 -d > " + TARGET + script + "'");
            commands.add(inTarget("sh -c 'cd /root && /bin/bash " + script + " > " + UserScript.logPathOf(no)
                    + " 2>&1; echo $? > " + FirstBootReportLayout.exitCodePathOf(no) + "'"));
        }
        return commands;
    }

    /**
     * 첫 부팅 완료 보고 유닛을 설치된 시스템에 심는다(E4-1-c-5, RHEL kickstart %post 와 같은 파일 · 권한). 원문은 base64 로 실어 YAML 과
     * 셸 따옴표가 깨지지 않게 한다. 유닛이 켜지지 않으면 보고 없이 시한이 닫으므로 이 명령들의 실패는 설치를 세운다.
     */
    private static List<String> firstBootReport(FirstBootReport report, Optional<OsSettingPlan> osSetting) {
        List<String> commands = new ArrayList<>();
        String parents = FirstBootReportLayout.parentDirectories().stream().map(dir -> TARGET + dir).collect(Collectors.joining(" "));
        commands.add("sh -c 'mkdir -p " + parents + " " + TARGET + FirstBootReportLayout.SPV_DIR + " && chmod "
                + FirstBootReportLayout.SPV_DIR_MODE + " " + TARGET + FirstBootReportLayout.SPV_DIR + "'");
        FirstBootReportLayout.files(report, osSetting)
                .forEach(file -> commands.add(writeFile(file.content(), TARGET + file.path(), file.mode())));
        commands.add(inTarget(FirstBootReportLayout.BANNER_COMMAND));
        commands.add(inTarget(FirstBootReportLayout.ENABLE_COMMAND));
        return commands;
    }

    private static String writeFile(String text, String path, String mode) {
        return "sh -c 'echo " + base64(text) + " | base64 -d > " + path + " && chmod " + mode + " " + path + "'";
    }

    /** 설치 프로그램이 오류로 멈추면 로그 끝을 한 번 보낸다(E4-1-c-5). 스크립트는 언제나 0 으로 끝나 다른 error-commands 를 막지 않는다. */
    private static String errorReport(AutoinstallRuntime runtime) {
        return "sh -c 'echo " + base64(FirstBootReportAssets.installFailedScript()) + " | base64 -d > /tmp/spv-install-failed.sh && sh"
                + " /tmp/spv-install-failed.sh " + InstallToken.check(runtime.errorReportUrl()) + " "
                + InstallToken.check(runtime.report().guestToken().value()) + "'";
    }

    private static String base64(String text) {
        return Base64.getEncoder().encodeToString((text + "\n").getBytes(StandardCharsets.UTF_8));
    }

    /** useradd 는 비밀번호를 잠근 채 만든다. 비밀번호가 있을 때만 crypt 를 넣는다. */
    private static List<String> addUser(InstallUser user) {
        String name = InstallToken.check(user.name());
        List<String> commands = new ArrayList<>();
        commands.add(inTarget("useradd -m -s /bin/bash " + (user.sudoer() ? "-G sudo " : "") + name));
        user.crypt().ifPresent(crypt -> commands.add(inTarget("usermod -p '" + InstallToken.check(crypt) + "' " + name)));
        return commands;
    }

    private static String inTarget(String command) {
        return "curtin in-target -- " + command;
    }

    private static Map<String, Object> map(String key, Object value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(key, value);
        return map;
    }

    private static String yaml(Map<String, Object> root) {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setIndent(2);
        options.setWidth(Integer.MAX_VALUE);
        options.setSplitLines(false);
        return new Yaml(options).dump(root);
    }
}
