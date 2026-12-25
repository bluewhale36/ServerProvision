package com.example.serverprovision.execution.engine.osinstall;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * anaconda 텍스트 설치의 필수 항목(HF62). 무입력 설치에서 항목이 비면 설치 프로그램이
 * {@code CmdlineError: The following mandatory spokes are not completed:} 뒤에 항목 제목을 적고 멈춘다. 화면에는 제목 원문 대신 정의서의 말로 보인다.
 */
enum MandatorySpoke {

    DESTINATION("Installation Destination", "디스크와 파티션"),
    SOFTWARE("Software Selection", "패키지 선택"),
    ROOT_PASSWORD("Root Password", "root 비밀번호"),
    USER("User Creation", "사용자 계정"),
    /** 정의서 항목이 아니다. 원인은 {@link InstallerErrorCause#INSTALL_SOURCE_INCOMPLETE} 가 따로 맡는다. */
    SOURCE("Installation Source", null);

    private static final Pattern MARKER = Pattern.compile("mandatory spokes are not completed:");
    /** 보고 스크립트가 줄바꿈을 공백으로 바꾸므로 항목 목록은 다음 로그 줄의 시각이나 다음 프레임에서 끝난다. */
    private static final Pattern LIST_END = Pattern.compile("\\d{2}:\\d{2}:\\d{2},\\d{3}|Traceback|File \"");
    private static final int LIST_WINDOW = 300;

    private final String title;
    private final String screenLabel;

    MandatorySpoke(String title, String screenLabel) {
        this.title = title;
        this.screenLabel = screenLabel;
    }

    /** 화면에 보일 정의서의 말. 정의서 항목이 아니면 empty. */
    Optional<String> screenLabel() {
        return Optional.ofNullable(screenLabel);
    }

    /**
     * 로그 끝에 필수 항목 미완 문장이 있으면 비어 있는 항목들(모르는 제목은 빠져 빈 목록일 수 있다). 문장이 없으면 empty.
     * 같은 문장이 오류 줄과 traceback 에 거듭 나오므로 마지막 것을 읽는다. 제목은 메이저마다 대소문자가 달라 대소문자를 가리지 않는다.
     */
    static Optional<List<MandatorySpoke>> incompleteIn(String log) {
        Matcher marker = MARKER.matcher(log);
        int listStart = -1;
        while (marker.find()) {
            listStart = marker.end();
        }
        if (listStart < 0) {
            return Optional.empty();
        }
        String list = listAt(log, listStart).toLowerCase(Locale.ROOT);
        return Optional.of(Arrays.stream(values()).filter(spoke -> list.contains(spoke.title.toLowerCase(Locale.ROOT))).toList());
    }

    private static String listAt(String log, int start) {
        String window = log.substring(start, Math.min(log.length(), start + LIST_WINDOW));
        Matcher end = LIST_END.matcher(window);
        return end.find() ? window.substring(0, end.start()) : window;
    }
}
