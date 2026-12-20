package com.example.serverprovision.execution.engine.osinstall.firstboot;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** HF56 — 설치 오류 보고 스크립트를 실제 sh 로 돌린다. 네트워크 대신 가짜 curl 이 본문 · 머리 · 주소를 파일에 남긴다. */
class InstallFailedScriptTest {

    private static final String TOKEN = "0123456789abcdef0123456789abcdef";

    @TempDir Path root;
    private Path bin;

    @BeforeEach
    void setUp() throws IOException {
        assumeTrue(Files.isExecutable(Path.of("/bin/sh")), "/bin/sh 없음");
        bin = Files.createDirectories(root.resolve("fakebin"));
        Path curl = Files.writeString(bin.resolve("curl"), "#!/bin/sh\nprintf '%s\\n' \"$@\" > \"" + root.resolve("curl.args") + "\"\nexit 7\n");
        Files.setPosixFilePermissions(curl, PosixFilePermissions.fromString("rwxr-xr-x"));
    }

    @Test
    @DisplayName("인자로 받은 단계 이름과 로그 파일들의 끝을 한 번 보내고, 없는 로그는 건너뛰며, curl 이 실패해도 0 으로 끝난다")
    void sendsGivenLogs() throws Exception {
        Path a = Files.writeString(root.resolve("anaconda.log"), "line1\nTraceback \"quoted\" \\ back\n");
        Path b = Files.writeString(root.resolve("packaging.log"), "pkg error\n");

        int exit = run("http://pxe.example/api/pxe/v1/agent/rhel/install-failed", "anaconda",
                a.toString(), root.resolve("missing.log").toString(), b.toString());

        assertThat(exit).isZero();
        List<String> args = Files.readAllLines(root.resolve("curl.args"));
        assertThat(args).contains("X-Guest-Token: " + TOKEN, "http://pxe.example/api/pxe/v1/agent/rhel/install-failed");
        String body = args.get(args.indexOf("--data") + 1);
        assertThat(body).startsWith("{\"stage\":\"anaconda\",\"logTail\":\"")
                .contains("line1", "Traceback quoted  back", "pkg error")
                .doesNotContain("\\\"");
    }

    @Test
    @DisplayName("3,900 자를 넘으면 끝을 남긴다(실패에 가까운 마지막 로그의 마지막 줄), 본문은 JSON 으로 읽힌다")
    void keepsTheEnd() throws Exception {
        Path first = Files.writeString(root.resolve("first.log"), ("x".repeat(300) + "\n").repeat(20));
        Path last = Files.writeString(root.resolve("last.log"), "the failing line\n");

        assertThat(run("http://pxe.example/err", "autoinstall", first.toString(), last.toString())).isZero();

        List<String> args = Files.readAllLines(root.resolve("curl.args"));
        String body = args.get(args.indexOf("--data") + 1);
        java.util.Map<?, ?> json = new tools.jackson.databind.ObjectMapper().readValue(body, java.util.Map.class);
        String tail = (String) json.get("logTail");
        assertThat(tail).hasSize(3900).endsWith("the failing line");
        assertThat(json.get("stage")).isEqualTo("autoinstall");
    }

    private int run(String url, String stage, String... logs) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("/bin/sh", "-c", FirstBootReportAssets.installFailedScript(), "spv-install-failed",
                url, TOKEN, stage));
        command.addAll(List.of(logs));
        ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
        pb.environment().put("PATH", bin + ":/usr/bin:/bin");
        Process p = pb.start();
        assertThat(p.waitFor(20, TimeUnit.SECONDS)).isTrue();
        return p.exitValue();
    }
}
