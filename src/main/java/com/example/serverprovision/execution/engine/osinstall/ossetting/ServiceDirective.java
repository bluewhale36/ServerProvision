package com.example.serverprovision.execution.engine.osinstall.ossetting;

import java.util.Objects;
import java.util.regex.Pattern;

/** 설치 설정에 실을 서비스 하나와 그 지시(kickstart {@code %post} 와 autoinstall late-commands 의 {@code systemctl}, HF55). */
public record ServiceDirective(String name, ServiceIntent intent) {

    /**
     * 서비스 이름 형식. 저장 검증({@code ServiceDirectiveRequest})과 설치 설정 생성이 함께 쓴다. 이름이 설치 뒤 단계의 셸 줄에 그대로 들어가므로
     * 셸 특수 문자를 받지 않는다. 역슬래시(systemd 이스케이프)도 받지 않는다(E4-1-b-7).
     */
    public static final String NAME_REGEX = "^[A-Za-z0-9:_.@-]+$";
    private static final Pattern NAME = Pattern.compile(NAME_REGEX);

    public ServiceDirective {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(intent, "intent");
    }

    /** 셸 줄에 넣기 전의 마지막 방어선. 저장 검증을 지난 값이면 늘 맞으므로, 어긋나면 저장본이 바깥에서 바뀐 것이다(HF55 CP5 D-1). */
    static String shellSafe(String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalStateException("설치 설정에 넣을 수 없는 서비스 이름: [" + name + "]");
        }
        return name;
    }
}
