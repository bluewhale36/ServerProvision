package com.example.serverprovision.execution.engine.osinstall.ossetting;

import java.util.Objects;

/** 설치 중 차례로 실행할 사용자 쉘 스크립트. 번호는 목록 순서(1 부터)이고 실행 기록 파일 이름에 쓴다. */
public record UserScript(String fileName, String content) {

    /** 실행 기록 파일 이름의 앞부분({@code /root/spv-script-<번호>.log}). 첫 부팅 보고 뒤에도 남겨 운영자가 서버에서 확인한다. RHEL · Ubuntu 공통. */
    public static final String LOG_PREFIX = "/root/spv-script-";

    public static String logPathOf(int no) {
        return LOG_PREFIX + no + ".log";
    }

    public UserScript {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(content, "content");
    }

    @Override
    public String toString() {
        return "UserScript[fileName=" + fileName + ", bytes=" + content.length() + "]";
    }
}
