package com.example.serverprovision.execution.engine.osinstall.firstboot;

import com.example.serverprovision.execution.engine.osinstall.InstallToken;

import java.util.List;

/**
 * 설치 프로그램이 오류로 멈췄을 때 보고 스크립트가 읽을 로그(HF56). 계열마다 단계 이름과 로그 파일만 다르고 스크립트와 서버 창구 모양은
 * 같다. 보고 스크립트는 설치 프로그램 환경의 {@link #SCRIPT_PATH} 에 두고 부른다.
 */
public enum InstallerLogSource {

    /**
     * Ubuntu autoinstall(subiquity · curtin) 의 error-commands. 스크립트가 끝 3,900 자를 남기므로 원인이 남는 로그를 맨 뒤에 둔다. 12-19 실기의
     * 원인(설치 뒤 단계 traceback)은 subiquity 서버 로그에 있었다(HF56 CP5 O-R1).
     */
    SUBIQUITY("autoinstall", List.of("/var/log/installer/curtin-install.log", "/var/log/installer/subiquity-server-debug.log")),
    /**
     * RHEL 계열 kickstart(anaconda) 의 {@code %onerror}. 멈춘 까닭(필수 항목 미완 문장, 예외)은 anaconda.log 끝에 남으므로 맨 뒤에 둔다. 앞에 두면
     * 뒤 로그가 3,900 자를 채워 잘린다(HF62 실제 설치에서 확인).
     */
    ANACONDA("anaconda", List.of("/tmp/packaging.log", "/tmp/storage.log", "/tmp/program.log", "/tmp/anaconda.log"));

    public static final String SCRIPT_PATH = "/tmp/spv-install-failed.sh";

    private final String stage;
    private final List<String> logs;

    InstallerLogSource(String stage, List<String> logs) {
        this.stage = stage;
        this.logs = logs;
    }

    /** 스크립트를 부르는 셸 명령. 인자 = 보고 주소, 게스트 토큰, 단계 이름, 로그 파일들. */
    public String invocation(String reportUrl, String guestToken) {
        return "sh " + SCRIPT_PATH + " " + InstallToken.check(reportUrl) + " " + InstallToken.check(guestToken) + " " + stage
                + " " + String.join(" ", logs);
    }
}
