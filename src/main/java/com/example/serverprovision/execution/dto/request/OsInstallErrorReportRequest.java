package com.example.serverprovision.execution.dto.request;

import jakarta.validation.constraints.Size;

/**
 * 설치 프로그램의 오류 보고(E4-1-c-5). Ubuntu autoinstall 의 error-commands 가 한 번 보낸다. 계열 공통 모양이라 RHEL kickstart 의
 * {@code %onerror} 도 같은 창구 모양을 쓴다(후속 단계).
 *
 * @param stage   설치 프로그램이 알린 단계. 비어도 된다
 * @param logTail 설치 로그의 끝. 운영자가 원인을 찾는 데 쓰고 원장 meta {@code installerLog} 에 남는다(detail 은 화면 문장)
 */
public record OsInstallErrorReportRequest(
        @Size(max = 64, message = "stage 는 64자 이내여야 합니다.")
        String stage,
        @Size(max = 4000, message = "logTail 은 4000자 이내여야 합니다.")
        String logTail
) {

    /** 원장 meta {@code installerLog} 에 적는 운영 기록(화면에는 내지 않는다). */
    public String installerLog() {
        return "stage=" + (stage == null ? "" : stage) + "\n" + (logTail == null ? "" : logTail);
    }
}
