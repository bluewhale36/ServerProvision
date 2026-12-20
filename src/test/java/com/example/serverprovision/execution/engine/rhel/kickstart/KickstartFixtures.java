package com.example.serverprovision.execution.engine.rhel.kickstart;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReport;
import com.example.serverprovision.execution.engine.osinstall.InstallDisk;

import com.example.serverprovision.execution.engine.osinstall.InstallPartition;
import com.example.serverprovision.execution.engine.osinstall.InstallUser;
import com.example.serverprovision.execution.engine.rhel.RhelInstallTarget;
import com.example.serverprovision.execution.vo.GuestToken;
import com.example.serverprovision.management.os.enums.RhelRelease;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 골든 파일 3 개의 입력. 해시는 고정 예시 문자열(실제 계산 아님). CP5 ksvalidator 하네스도 같은 입력을 쓴다. */
public final class KickstartFixtures {

    static final String ROOT_CRYPT = "$6$exRootSalt$exampleRootCryptNotComputed";
    static final String USER_CRYPT = "$6$exUserSalt$exampleUserCryptNotComputed";
    /** 예시 게스트 토큰(자리표시 값). 골든에서 env heredoc 에만 나와야 한다. */
    static final String GUEST_TOKEN = "0123456789abcdef0123456789abcdef";
    static final FirstBootReport REPORT = FirstBootReport.of("http://pxe.example", "/api/pxe/v1/agent/rhel/complete", new GuestToken(GUEST_TOKEN),
            UUID.fromString("4c4c4544-0042-3510-8051-b4c04f4e3332"), "To Be Filled By O.E.M.",
            UUID.fromString("00000000-0000-0000-0000-000000000042"));
    static final KickstartRuntime RUNTIME = new KickstartRuntime(
            "http://pxe.example/api/pxe/v1/rhel/TOKEN/tree", new InstallDisk("wwn-0x5000c500a1b2c3d4"), REPORT,
            "http://pxe.example/api/pxe/v1/agent/rhel/install-failed");

    private KickstartFixtures() {
    }

    static List<InstallPartition> basicPreset() {
        return List.of(
                new InstallPartition("/boot/efi", "efi", 1024, false),
                new InstallPartition("/boot", "ext4", 1024, false),
                new InstallPartition("swap", "swap", 16384, false),
                new InstallPartition("/", "ext4", 1, true));
    }

    static List<InstallPartition> xfsPreset() {
        return List.of(
                new InstallPartition("/boot/efi", "efi", 600, false),
                new InstallPartition("/boot", "xfs", 1024, false),
                new InstallPartition("swap", "swap", 8192, false),
                new InstallPartition("/", "xfs", 1, true),
                new InstallPartition("/var", "xfs", 51200, false));
    }

    /** Rocky 9 기본: root 있음 · sudo 사용자 · 기본 프리셋 · UTC · KDump 켬 · 그룹 하나. */
    public static RhelInstallTarget rocky9() {
        return new RhelInstallTarget(RhelRelease.R9, "Asia/Seoul", true, basicPreset(),
                Optional.of(ROOT_CRYPT), false,
                List.of(new InstallUser("admin", Optional.of(USER_CRYPT), true)),
                "^server-product-environment", List.of("development"), true);
    }

    /** Rocky 10: root SSH 허용 · 그룹 둘. */
    public static RhelInstallTarget rocky10() {
        return new RhelInstallTarget(RhelRelease.R10, "Asia/Seoul", true, basicPreset(),
                Optional.of(ROOT_CRYPT), true,
                List.of(new InstallUser("admin", Optional.of(USER_CRYPT), true)),
                "^server-product-environment", List.of("development", "system-tools"), true);
    }

    /** Rocky 8: root 잠금 · sudo 사용자 + 비밀번호 없는 사용자 · XFS 프리셋 · UTC 끔 · KDump 끔 · 그룹 없음. */
    public static RhelInstallTarget rocky8() {
        return new RhelInstallTarget(RhelRelease.R8, "Asia/Seoul", false, xfsPreset(),
                Optional.empty(), false,
                List.of(new InstallUser("admin", Optional.of(USER_CRYPT), true),
                        new InstallUser("viewer", Optional.empty(), false)),
                "^minimal-environment", List.of(), false);
    }
}
