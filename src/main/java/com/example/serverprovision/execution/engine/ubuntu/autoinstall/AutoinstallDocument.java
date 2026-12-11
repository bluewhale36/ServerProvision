package com.example.serverprovision.execution.engine.ubuntu.autoinstall;

/** cloud-init NoCloud 가 받는 두 파일(E4-1-c-3). 둘 다 서빙해야 설치 프로그램이 설정을 읽는다. */
public record AutoinstallDocument(String userData, String metaData) {
}
