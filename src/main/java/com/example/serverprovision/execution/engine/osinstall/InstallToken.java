package com.example.serverprovision.execution.engine.osinstall;

import java.util.regex.Pattern;

/**
 * 설치 설정(kickstart 줄 · autoinstall 의 셸 명령)에 끼워 넣는 값의 마지막 방어선. 값은 정의서 검증(마운트포인트 · 사용자명 ·
 * IANA 시간대 패턴)과 comps 코드에서 오므로 여기에 걸리면 프로그램 오류다. 공백 · 따옴표 · # · 역슬래시 · 개행이 줄을 쪼개거나
 * 주석으로 만든다(E4-1-c-3 에서 RHEL 전용 이름을 계열 공통으로 옮김).
 */
public final class InstallToken {

    private static final Pattern UNSAFE = Pattern.compile("[\\s'\"#\\\\]");

    private InstallToken() {
    }

    public static String check(String value) {
        if (value == null || value.isEmpty() || UNSAFE.matcher(value).find()) {
            throw new IllegalStateException("설치 설정에 넣을 수 없는 값: [" + value + "]");
        }
        return value;
    }
}
