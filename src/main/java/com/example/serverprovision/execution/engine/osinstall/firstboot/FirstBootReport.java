package com.example.serverprovision.execution.engine.osinstall.firstboot;
import com.example.serverprovision.execution.engine.osinstall.InstallToken;

import com.example.serverprovision.execution.vo.GuestToken;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 첫 부팅 완료 보고 유닛이 설치 설정(kickstart · autoinstall)에 싣는 재료(E4-1-b-5, E4-1-c-5 에서 계열 공통으로 옮김). 값은 env 파일에
 * 작은따옴표로 들어가므로 한 줄에 공백 · 따옴표가 없어야 한다.
 * {@link #toString()} 은 토큰을 가린다.
 *
 * @param consoleSerial 콘솔 배너에 쓰는 보드 시리얼. {@link #consoleSerialOf} 로 정리한 값
 */
public record FirstBootReport(String reportUrl, GuestToken guestToken, UUID expectedSystemUuid, String consoleSerial,
                              String detailUrl) {

    private static final Pattern CONSOLE_UNSAFE = Pattern.compile("[^A-Za-z0-9._-]");
    private static final int CONSOLE_SERIAL_MAX = 64;

    public FirstBootReport {
        Objects.requireNonNull(guestToken, "guestToken");
        Objects.requireNonNull(expectedSystemUuid, "expectedSystemUuid");
        InstallToken.check(reportUrl);
        InstallToken.check(guestToken.value());
        InstallToken.check(consoleSerial);
        InstallToken.check(detailUrl);
    }

    /** 앱 기준 주소와 계열의 보고 경로(예 {@code /api/pxe/v1/agent/rhel/complete})로 보고 주소와 서버 상세 주소를 만든다. */
    public static FirstBootReport of(String baseUrl, String reportPath, GuestToken guestToken, UUID systemUuid, String boardSerial,
                                     UUID guestServerId) {
        return new FirstBootReport(baseUrl + reportPath, guestToken, systemUuid, consoleSerialOf(boardSerial),
                baseUrl + "/provisioning/server/" + guestServerId);
    }

    /** {@code /etc/spv/report.env} 의 다섯 줄. OS 설정 관측 목록은 계열 렌더러가 뒤에 붙인다. */
    public String envFile() {
        return String.join("\n",
                "SPV_REPORT_URL='" + reportUrl + "'",
                "SPV_GUEST_TOKEN='" + guestToken.value() + "'",
                "SPV_EXPECTED_UUID='" + expectedSystemUuid + "'",
                "SPV_SERIAL='" + consoleSerial + "'",
                "SPV_DETAIL_URL='" + detailUrl + "'");
    }

    /** 콘솔이 그릴 수 있는 글자만 남긴다. 그 밖의 글자는 '_', 64 자에서 자르고, 비면 '-'. */
    public static String consoleSerialOf(String raw) {
        if (raw == null || raw.isBlank()) {
            return "-";
        }
        String safe = CONSOLE_UNSAFE.matcher(raw.strip()).replaceAll("_");
        return safe.length() > CONSOLE_SERIAL_MAX ? safe.substring(0, CONSOLE_SERIAL_MAX) : safe;
    }

    @Override
    public String toString() {
        return "FirstBootReport[reportUrl=" + reportUrl + ", guestToken=***, expectedSystemUuid=" + expectedSystemUuid
                + ", consoleSerial=" + consoleSerial + ", detailUrl=" + detailUrl + "]";
    }
}
