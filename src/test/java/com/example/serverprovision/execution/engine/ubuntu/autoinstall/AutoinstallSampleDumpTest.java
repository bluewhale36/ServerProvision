package com.example.serverprovision.execution.engine.ubuntu.autoinstall;

import com.example.serverprovision.execution.engine.osinstall.InstallUser;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallTarget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * CP5 하네스용 표본 렌더(E4-1-c-3). {@code scripts/autoinstall-fixture/render-samples.sh} 가 {@code AUTOINSTALL_SAMPLES_DIR} 을 줄 때만 돈다.
 * plan 데모 프리셋 다섯과 같은 입력으로 user-data · meta-data 를 떨군다.
 */
@EnabledIfEnvironmentVariable(named = "AUTOINSTALL_SAMPLES_DIR", matches = ".+")
class AutoinstallSampleDumpTest {

    @Test
    void dumpPresets() throws IOException {
        Path dir = Files.createDirectories(Path.of(System.getenv("AUTOINSTALL_SAMPLES_DIR")));
        for (Map.Entry<String, UbuntuInstallTarget> preset : presets().entrySet()) {
            AutoinstallDocument doc = UbuntuAutoinstallRenderer.render(preset.getValue(), UbuntuAutoinstallFixtures.RUNTIME);
            Files.writeString(dir.resolve(preset.getKey() + ".user-data"), doc.userData());
            Files.writeString(dir.resolve(preset.getKey() + ".meta-data"), doc.metaData());
        }
    }

    private static Map<String, UbuntuInstallTarget> presets() {
        String crypt = UbuntuAutoinstallFixtures.OPS_CRYPT;
        String dev = UbuntuAutoinstallFixtures.DEV_CRYPT;
        Map<String, UbuntuInstallTarget> presets = new LinkedHashMap<>();
        presets.put("p1-basic", UbuntuAutoinstallFixtures.basic());
        presets.put("p2-three-users", target(true, true, true, List.of(
                new InstallUser("ops", Optional.of(crypt), true),
                new InstallUser("dev", Optional.of(dev), true),
                new InstallUser("qa", Optional.of(dev), false))));
        presets.put("p3-identity-not-sudo", target(true, true, true, List.of(new InstallUser("ops", Optional.of(crypt), false))));
        presets.put("p4-no-password", target(true, true, true, List.of(
                new InstallUser("ops", Optional.empty(), true), new InstallUser("dev", Optional.empty(), false))));
        presets.put("p5-local-rtc-no-ssh", target(false, false, false, List.of(new InstallUser("ops", Optional.of(crypt), true))));
        return presets;
    }

    private static UbuntuInstallTarget target(boolean utc, boolean ssh, boolean pw, List<InstallUser> users) {
        return new UbuntuInstallTarget("ubuntu-node-01", "Asia/Seoul", utc, UbuntuAutoinstallFixtures.basicPartitions(), users, ssh, ssh && pw);
    }
}
