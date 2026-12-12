package com.example.serverprovision.execution.engine.ubuntu.autoinstall;

import com.example.serverprovision.execution.engine.osinstall.InstallDisk;
import com.example.serverprovision.execution.engine.osinstall.InstallPartition;
import com.example.serverprovision.execution.engine.osinstall.InstallUser;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReport;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallTarget;
import com.example.serverprovision.execution.vo.GuestToken;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** E4-1-c-3 렌더러 시험 재료. crypt 는 계산하지 않은 표본 문자열이다. plan 데모 프리셋과 같은 값을 쓴다. */
public final class UbuntuAutoinstallFixtures {

    public static final String OPS_CRYPT = "$6$exOpsSalt$exampleOpsCryptNotComputed";
    public static final String DEV_CRYPT = "$6$exDevSalt$exampleDevCryptNotComputed";
    public static final String GUEST_TOKEN = "0123456789abcdef0123456789abcdef";
    public static final FirstBootReport REPORT = FirstBootReport.of("http://pxe.example", "/api/pxe/v1/agent/ubuntu/complete",
            new GuestToken(GUEST_TOKEN), UUID.fromString("11111111-2222-3333-4444-555555555555"), "QG260700082",
            UUID.fromString("00000000-0000-0000-0000-000000000042"));
    public static final AutoinstallRuntime RUNTIME = new AutoinstallRuntime(
            new InstallDisk("wwn-0x5000c500a1b2c3d4"), "http://archive.ubuntu.com/ubuntu", "spv-00000000-0000-0000-0000-000000000042",
            REPORT, "http://pxe.example/api/pxe/v1/agent/ubuntu/install-failed");

    private UbuntuAutoinstallFixtures() {
    }

    /** 정의서 저장 규칙의 필수 넷(/boot/efi · /boot · swap · /), / 가 grow. */
    public static List<InstallPartition> basicPartitions() {
        return List.of(
                new InstallPartition("/boot/efi", "fat32", 1024, false),
                new InstallPartition("/", "ext4", 1, true),
                new InstallPartition("/boot", "ext4", 1024, false),
                new InstallPartition("swap", "swap", 4096, false));
    }

    /** 프리셋 "기본": ops(sudo) 하나, UTC, OpenSSH 설치 · 비밀번호 로그인 허용. */
    public static UbuntuInstallTarget basic() {
        return new UbuntuInstallTarget("ubuntu-node-01", "Asia/Seoul", true, basicPartitions(),
                List.of(new InstallUser("ops", Optional.of(OPS_CRYPT), true)), true, true);
    }

    /** golden: 사용자 셋(dev 는 sudo 아님, qa 는 비밀번호 없음), UTC 아님, 비밀번호 로그인 차단. */
    public static UbuntuInstallTarget golden() {
        return new UbuntuInstallTarget("ubuntu-node-01", "Asia/Seoul", false, basicPartitions(),
                List.of(new InstallUser("ops", Optional.of(OPS_CRYPT), true),
                        new InstallUser("dev", Optional.of(DEV_CRYPT), false),
                        new InstallUser("qa", Optional.empty(), true)),
                true, false);
    }
}
