package com.example.serverprovision.provisioning.setting.enums;

import com.example.serverprovision.management.os.enums.OSName;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * OS 계열 — 상수명 = 요청 JSON 의 2단 판별자({@code "osFamily"}) 문자열.
 *
 * <p>{@code WINDOWS} 는 U2-1 에서 자리만 예약했다가 E4-1-a-2 에서 실체화했다 — 소비자
 * ({@code WindowsInstallationRequest} · 계열 검사기 · 폼 분기)가 생긴 시점이 곧 추가 시점이라는 원칙 그대로다.
 * management 쪽 계열과의 사상은 상수마다 짝지은 {@link #source} 하나다(옵션 조립 · 지원 판정이 함께 읽는다).</p>
 */
@RequiredArgsConstructor
@Getter
public enum OSFamily {

    RHEL_BASED("RHEL 계열", com.example.serverprovision.management.os.enums.OSFamily.RHEL_BASED, true) {
        @Override
        public boolean isSelinuxManaged() {
            return true;
        }

        @Override
        public boolean isCompsSelectable() {
            return true;
        }
    },
    DEBIAN_BASED("Debian 계열", com.example.serverprovision.management.os.enums.OSFamily.DEBIAN_BASED, true) {
        @Override
        public boolean isFirstUserSudoFixed() {
            return true;
        }
    },
    WINDOWS("Windows 계열", com.example.serverprovision.management.os.enums.OSFamily.WINDOWS_BASED, false);

    /** OS 설정을 쓸 수 없는 계열을 고른 정의서의 저장 거절 문구. 폼의 잠금 안내도 같은 문장을 쓴다(E4-1-b-7). */
    public static final String OS_SETTING_UNSUPPORTED = "OS 설정은 RHEL 계열과 Ubuntu 를 설치할 때만 쓸 수 있습니다.";

    private final String displayName;
    private final com.example.serverprovision.management.os.enums.OSFamily source;

    /** OS 설정 단계를 실행할 수 있는 계열인가. 저장 가드와 폼 잠금이 함께 읽는다(E4-1-b-7, Ubuntu 는 E4-1-c-6 에서 연다). */
    private final boolean osSettingSupported;

    /** 등록된 OS 이름이 속한 정의서 계열(요청 판별자와 같은 축). */
    public static OSFamily of(OSName osName) {
        return Arrays.stream(values())
                .filter(f -> f.source == osName.getFamily())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("정의서 계열 사상이 없는 OS 계열: " + osName.getFamily()));
    }

    /** 정의서가 SELinux 모드를 정하는 계열인가. 상세 카드와 폼의 SELinux 칸이 함께 읽는다(Ubuntu 는 AppArmor 라 항목이 없다). */
    public boolean isSelinuxManaged() {
        return false;
    }

    /** ISO 의 comps.xml 에서 설치 환경과 패키지 그룹을 고르는 계열인가. ISO 고르기 창의 두 행이 읽는다. */
    public boolean isCompsSelectable() {
        return false;
    }

    /**
     * 첫 사용자가 늘 sudo 권한을 받는 계열인가(HF54). Ubuntu 는 첫 사용자를 설치 프로그램의 관리자 계정으로 만들고, 22.04 는 그 계정을
     * 첫 부팅 때 만들어 설치 중에 권한을 뺄 수 없다. 저장 검사와 폼의 첫 줄 잠금이 함께 읽는다.
     */
    public boolean isFirstUserSudoFixed() {
        return false;
    }

    /** 첫 사용자가 늘 sudo 권한을 받는 계열 이름들. 폼이 OS 설치 선택의 계열과 비교해 첫 줄 sudo 칸을 잠근다. */
    public static List<String> firstUserSudoFixedNames() {
        return namesMatching(OSFamily::isFirstUserSudoFixed);
    }

    /** OS 설정을 쓸 수 있는 계열 이름들. 폼이 OS 설치 선택의 계열과 비교한다. */
    public static List<String> osSettingSupportedNames() {
        return namesMatching(OSFamily::isOsSettingSupported);
    }

    /** SELinux 모드를 정하는 계열 이름들. 폼이 OS 설치 선택의 계열과 비교해 SELinux 칸을 보인다. */
    public static List<String> selinuxManagedNames() {
        return namesMatching(OSFamily::isSelinuxManaged);
    }

    private static List<String> namesMatching(Predicate<OSFamily> condition) {
        return Arrays.stream(values()).filter(condition).map(Enum::name).toList();
    }
}
