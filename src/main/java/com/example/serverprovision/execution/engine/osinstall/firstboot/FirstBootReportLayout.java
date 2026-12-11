package com.example.serverprovision.execution.engine.osinstall.firstboot;

import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan;

import java.util.List;
import java.util.Optional;

/**
 * 첫 부팅 보고 장치가 설치된 시스템에 놓이는 배치(E4-1-b-5 · E4-1-c-5) — 폴더, 파일 셋과 권한, 사용자 스크립트 자리, 심은 뒤 돌리는
 * 명령. RHEL(kickstart {@code %post} heredoc)과 Ubuntu(curtin base64 쓰기) 렌더러는 이 배치를 형식만 달리해 옮긴다. 보고 스크립트
 * ({@code spv-report.sh})가 같은 경로를 읽으므로 경로를 바꾸면 스크립트도 함께 고친다.
 */
public final class FirstBootReportLayout {

    /** 보고 설정과 사용자 스크립트를 두는 폴더. 토큰이 들어 있어 0700 이고, 첫 부팅 보고가 끝나면 통째로 지워진다. */
    public static final String SPV_DIR = "/etc/spv";
    public static final String SPV_DIR_MODE = "0700";
    public static final String SCRIPT_DIR = SPV_DIR + "/scripts";

    private static final String REPORTER = "/usr/local/sbin/spv-report";
    private static final String UNIT = "/etc/systemd/system/spv-report.service";

    /** 심은 뒤 차례로 돌린다 — 로그인 배너(대상 서버 표시)를 쓰고, 다음 부팅에 보고하도록 유닛을 켠다. */
    public static final String BANNER_COMMAND = REPORTER + " banner";
    public static final String ENABLE_COMMAND = "systemctl enable spv-report.service";

    /** 설치된 시스템에 놓을 파일 하나 — 경로, 권한, 원문. */
    public record PlacedFile(String path, String mode, String content) {
    }

    private FirstBootReportLayout() {
    }

    /** {@link #SPV_DIR} 말고 파일이 놓일 부모 폴더. */
    public static List<String> parentDirectories() {
        return List.of("/usr/local/sbin", "/etc/systemd/system");
    }

    /** 보고 설정(토큰과 OS 설정 관측 목록) · 보고 스크립트 · systemd 유닛. */
    public static List<PlacedFile> files(FirstBootReport report, Optional<OsSettingPlan> osSetting) {
        return List.of(
                new PlacedFile(SPV_DIR + "/report.env", "0600", report.envFile() + osSetting.map(OsSettingPlan::reportChecks).orElse("")),
                new PlacedFile(REPORTER, "0700", FirstBootReportAssets.script()),
                new PlacedFile(UNIT, "0644", FirstBootReportAssets.unit()));
    }

    /** SELinux 문맥을 되돌릴 자리(RHEL) — 심은 파일과 배너가 쓰는 폴더. */
    public static List<String> labeledPaths() {
        return List.of(SPV_DIR, REPORTER, UNIT, "/etc/issue.d");
    }

    /** 사용자 스크립트 원문의 자리(번호는 1 부터). */
    public static String scriptPathOf(int no) {
        return SCRIPT_DIR + "/" + no + ".sh";
    }

    /** 사용자 스크립트 종료 코드 파일 — 첫 부팅 보고가 읽는다. */
    public static String exitCodePathOf(int no) {
        return SCRIPT_DIR + "/" + no + ".rc";
    }
}
