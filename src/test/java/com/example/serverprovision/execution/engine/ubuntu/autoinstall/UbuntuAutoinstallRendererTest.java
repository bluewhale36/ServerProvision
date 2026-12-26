package com.example.serverprovision.execution.engine.ubuntu.autoinstall;

import com.example.serverprovision.execution.engine.osinstall.InstallUser;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallTarget;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.example.serverprovision.execution.engine.ubuntu.autoinstall.UbuntuAutoinstallFixtures.RUNTIME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** E4-1-c-3 — 정의서 목표 + 실행 재료 → user-data · meta-data. 골든 파일은 plan Y1 의 모양이다. */
class UbuntuAutoinstallRendererTest {

    private static String userData(UbuntuInstallTarget target) {
        return UbuntuAutoinstallRenderer.render(target, RUNTIME).userData();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> autoinstall(UbuntuInstallTarget target) {
        Map<String, Object> root = new Yaml().load(userData(target));
        return (Map<String, Object>) root.get("autoinstall");
    }

    @Test
    @DisplayName("골든 파일과 한 글자도 다르지 않고, 같은 입력이면 같은 출력이다")
    void golden_match() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/autoinstall/ubuntu-golden.yaml")) {
            String golden = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(userData(UbuntuAutoinstallFixtures.golden())).isEqualTo(golden);
        }
        assertThat(userData(UbuntuAutoinstallFixtures.golden())).isEqualTo(userData(UbuntuAutoinstallFixtures.golden()));
    }

    @Test
    @DisplayName("#cloud-config 머리와 고정 키: 설치 프로그램 갱신 끔, geoip 끔, updates security, meta-data instance-id")
    void fixedKeys() {
        AutoinstallDocument doc = UbuntuAutoinstallRenderer.render(UbuntuAutoinstallFixtures.basic(), RUNTIME);
        assertThat(doc.userData()).startsWith("#cloud-config\nautoinstall:\n");
        Map<String, Object> ai = autoinstall(UbuntuAutoinstallFixtures.basic());
        assertThat(ai.get("version")).isEqualTo(1);
        assertThat(ai.get("refresh-installer")).isEqualTo(Map.of("update", false));
        assertThat(((Map<?, ?>) ai.get("apt")).get("geoip")).isEqualTo(false);
        assertThat(ai.get("updates")).isEqualTo("security");
        assertThat(ai.get("shutdown")).isEqualTo("reboot");
        assertThat(doc.metaData()).isEqualTo("instance-id: spv-00000000-0000-0000-0000-000000000042\n");
    }

    @Test
    @DisplayName("기본 프리셋: sudo 인 첫 사용자 하나면 사용자 명령이 없고 UTC 면 adjtime 이 없다, late-commands 는 보고 유닛 6 줄뿐(E4-1-c-5)")
    void basic_onlyReportUnit() {
        Map<String, Object> ai = autoinstall(UbuntuAutoinstallFixtures.basic());
        assertThat((List<?>) ai.get("late-commands")).hasSize(6).noneMatch(c -> c.toString().contains("useradd") || c.toString().contains("adjtime"));
        assertThat(ai.get("ssh")).isEqualTo(Map.of("install-server", true, "allow-pw", true));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("HF54: identity 는 늘 crypt 비밀번호를 싣고 deluser 명령은 없다. sudo 아닌 identity 는 목표가 받지 않는다")
    void identity_alwaysPasswordNoDeluser() {
        UbuntuInstallTarget target = new UbuntuInstallTarget("node-01", "UTC", true, UbuntuAutoinstallFixtures.basicPartitions(),
                List.of(new InstallUser("ops", "$6$fixture$crypt", true)), false, false);
        Map<String, Object> ai = autoinstall(target);
        assertThat(((Map<?, ?>) ai.get("identity")).get("password")).isEqualTo("$6$fixture$crypt");
        assertThat((List<Object>) ai.get("late-commands")).noneMatch(c -> String.valueOf(c).contains("deluser"));
        assertThat(ai.get("ssh")).isEqualTo(Map.of("install-server", false, "allow-pw", false));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new UbuntuInstallTarget("node-01", "UTC", true,
                        UbuntuAutoinstallFixtures.basicPartitions(), List.of(new InstallUser("ops", "$6$fixture$crypt", false)), false, false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("파티션: ESP 만 boot 플래그 · grub_device, grow 는 맨 뒤 size -1, swap mount 경로는 빈 값, 크기는 바이트")
    void storage_rules() {
        List<?> config = (List<?>) ((Map<?, ?>) autoinstall(UbuntuAutoinstallFixtures.basic()).get("storage")).get("config");
        assertThat(config).hasSize(13);
        Map<?, ?> esp = (Map<?, ?>) config.get(1);
        assertThat(esp.get("flag")).isEqualTo("boot");
        assertThat(esp.get("grub_device")).isEqualTo(true);
        assertThat(((Number) esp.get("size")).longValue()).isEqualTo(1_073_741_824L);
        assertThat(((Map<?, ?>) config.get(4)).containsKey("flag")).isFalse();
        assertThat(((Map<?, ?>) config.get(9)).get("path")).isEqualTo("");
        Map<?, ?> last = (Map<?, ?>) config.get(10);
        assertThat(last.get("size")).isEqualTo(-1);
        assertThat(((Map<?, ?>) config.get(12)).get("path")).isEqualTo("/");
    }

    @Test
    @DisplayName("early-commands 는 by-id 를 풀어 자리표시자를 바꾸고, storage 의 디스크 경로는 자리표시자다")
    void diskPlaceholder() {
        Map<String, Object> ai = autoinstall(UbuntuAutoinstallFixtures.basic());
        assertThat((List<?>) ai.get("early-commands")).singleElement().asString()
                .contains("readlink -f /dev/disk/by-id/wwn-0x5000c500a1b2c3d4")
                .contains("s#" + UbuntuAutoinstallRenderer.DISK_PLACEHOLDER + "#$d#");
        Map<?, ?> disk = (Map<?, ?>) ((List<?>) ((Map<?, ?>) ai.get("storage")).get("config")).get(0);
        assertThat(disk.get("path")).isEqualTo(UbuntuAutoinstallRenderer.DISK_PLACEHOLDER);
    }

    @Test
    @DisplayName("셸에 끼우는 값에 공백 · 따옴표가 있으면 렌더하지 않는다(값 검사)")
    void unsafeValues_rejected() {
        UbuntuInstallTarget badHost = new UbuntuInstallTarget("node 01", "UTC", true, UbuntuAutoinstallFixtures.basicPartitions(),
                List.of(new InstallUser("ops", "$6$fixture$crypt", true)), true, true);
        assertThatThrownBy(() -> userData(badHost)).isInstanceOf(IllegalStateException.class);
        UbuntuInstallTarget badUser = new UbuntuInstallTarget("node-01", "UTC", true, UbuntuAutoinstallFixtures.basicPartitions(),
                List.of(new InstallUser("ops", "$6$fixture$crypt", true), new InstallUser("d'ev", "$6$fixture$crypt", false)), true, true);
        assertThatThrownBy(() -> userData(badUser)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("사용자가 없으면 목표를 만들 수 없다(identity 필수)")
    void noUsers_rejected() {
        assertThatThrownBy(() -> new UbuntuInstallTarget("node-01", "UTC", true, UbuntuAutoinstallFixtures.basicPartitions(),
                List.of(), true, true)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("E4-1-c-5 보고 유닛: report.env · spv-report · 유닛을 base64 로 /target 에 쓰고 유닛을 켠다, 원문은 RHEL 과 같다")
    void firstBootReportUnit() {
        List<?> late = (List<?>) autoinstall(UbuntuAutoinstallFixtures.basic()).get("late-commands");
        assertThat(decoded(late, "/target/etc/spv/report.env")).isEqualTo(UbuntuAutoinstallFixtures.REPORT.envFile() + "\n");
        assertThat(decoded(late, "/target/usr/local/sbin/spv-report"))
                .isEqualTo(com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReportAssets.script() + "\n");
        assertThat(late.get(late.size() - 2)).isEqualTo("curtin in-target -- /usr/local/sbin/spv-report banner");
        assertThat(late.get(late.size() - 1)).isEqualTo("curtin in-target -- systemctl enable spv-report.service");
    }

    @Test
    @DisplayName("E4-1-c-5 error-commands: 오류 보고 스크립트를 풀어 오류 창구 주소와 게스트 토큰으로 한 번 돌린다")
    void errorCommands() {
        List<?> errors = (List<?>) autoinstall(UbuntuAutoinstallFixtures.basic()).get("error-commands");
        assertThat(errors).singleElement().asString()
                .contains("base64 -d > /tmp/spv-install-failed.sh")
                .endsWith("sh /tmp/spv-install-failed.sh http://pxe.example/api/pxe/v1/agent/ubuntu/install-failed "
                        + UbuntuAutoinstallFixtures.GUEST_TOKEN
                        + " autoinstall /var/log/installer/curtin-install.log /var/log/installer/subiquity-server-debug.log'");
    }

    private static String decoded(List<?> late, String path) {
        String line = late.stream().map(Object::toString).filter(c -> c.contains("> " + path + " ")).findFirst().orElseThrow();
        String b64 = line.substring(line.indexOf("echo ") + 5, line.indexOf(" | base64 -d"));
        return new String(java.util.Base64.getDecoder().decode(b64), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static UbuntuInstallTarget withOsSetting(List<String> packages, List<com.example.serverprovision.execution.engine.osinstall.ossetting.UserScript> scripts) {
        UbuntuInstallTarget b = UbuntuAutoinstallFixtures.basic();
        return new UbuntuInstallTarget(b.hostname(), b.timezone(), b.utc(), b.partitions(), b.users(), b.installSshServer(),
                b.sshPasswordLogin(), Optional.of(new com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan(Optional.empty(),
                List.of(new com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceDirective("chronyd",
                                com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceIntent.ENABLE),
                        new com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceDirective("ufw",
                                com.example.serverprovision.execution.engine.osinstall.ossetting.ServiceIntent.DISABLE)),
                packages, scripts)));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("E4-1-c-6 OS 설정: packages 키, 서비스는 || true, 스크립트는 base64 로 써서 in-target 실행 · rc 기록, 관측 목록은 report.env 에(SELinux 키 없음)")
    void osSetting_lines() {
        Map<String, Object> ai = autoinstall(withOsSetting(List.of("vim", "tmux"),
                List.of(new com.example.serverprovision.execution.engine.osinstall.ossetting.UserScript("a.sh", "echo 'a'"),
                        new com.example.serverprovision.execution.engine.osinstall.ossetting.UserScript("b.sh", "exit 3"))));
        assertThat(ai.get("packages")).isEqualTo(List.of("vim", "tmux"));
        List<String> late = (List<String>) ai.get("late-commands");
        assertThat(late).contains("curtin in-target -- sh -c 'systemctl enable chronyd || true'",
                "curtin in-target -- sh -c 'systemctl disable ufw || true'",
                "curtin in-target -- sh -c 'cd /root && /bin/bash /etc/spv/scripts/2.sh > /root/spv-script-2.log 2>&1; echo $? > /etc/spv/scripts/2.rc'");
        String encoded = java.util.Base64.getEncoder().encodeToString("echo 'a'\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(late).contains("sh -c 'echo " + encoded + " | base64 -d > /target/etc/spv/scripts/1.sh'");
        assertThat(late.indexOf("curtin in-target -- sh -c 'systemctl enable chronyd || true'"))
                .isLessThan(late.indexOf(late.stream().filter(c -> c.contains("report.env")).findFirst().orElseThrow()));
        String env = new String(java.util.Base64.getDecoder().decode(late.stream().filter(c -> c.contains("/target/etc/spv/report.env"))
                .findFirst().orElseThrow().replaceAll(".*echo (\\S+) \\| base64.*", "$1")), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(env).contains("SPV_CHECK_SERVICES='chronyd ufw'", "SPV_CHECK_PACKAGES='vim tmux'", "SPV_SCRIPT_COUNT='2'")
                .doesNotContain("SPV_CHECK_SELINUX");
    }

    @Test
    @DisplayName("E4-1-c-6 OS 설정에 패키지가 없으면 packages 키를 두지 않는다, OS 설정이 없으면 관측 목록도 없다")
    void osSetting_noPackagesOmitsKey() {
        assertThat(autoinstall(withOsSetting(List.of(), List.of()))).doesNotContainKey("packages");
        assertThat(autoinstall(UbuntuAutoinstallFixtures.basic())).doesNotContainKey("packages");
    }
}
