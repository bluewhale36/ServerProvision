package com.example.serverprovision.execution.engine.osinstall;

import com.example.serverprovision.execution.enums.RetryBlock;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 설치 프로그램 오류 보고의 로그 끝에서 알아낸 원인(HF56). 원장 사유 코드는 늘 {@code INSTALLER_ERROR} 이고, 이 원인은 화면 문장과
 * 재시도 막음을 정한다. 위 상수부터 차례로 보고 처음 맞는 것을 쓴다. 어느 것도 맞지 않으면 {@link #UNKNOWN}(지금 일반 문장, 재시도 열림).
 * 재시도는 정의서 탓이 확실할 때만 막는다. 잘못 막으면 운영자가 서버를 회수했다가 다시 투입해야 하기 때문이다.
 */
public enum InstallerErrorCause {

    /** apt 가 정의서의 추가 패키지 이름을 찾지 못했다고 말했다. 같은 할당으로 다시 해도 같은 자리에서 실패하므로 재시도를 막는다. */
    MISSING_PACKAGE(Optional.of(RetryBlock.OS_INSTALL_DEFINITION)) {
        @Override
        List<String> namesIn(String log, List<String> definitionPackages) {
            return definitionPackages.stream()
                    .filter(name -> Pattern.compile("Unable to locate package " + Pattern.quote(name) + BOUNDARY_AFTER
                            + "|Package '" + Pattern.quote(name) + "' has no installation candidate").matcher(log).find())
                    .toList();
        }

        @Override
        String messageOf(String names) {
            return "추가 패키지(" + names + ")를 찾지 못해 설치가 멈췄습니다.";
        }
    },
    /**
     * 설치 뒤 단계의 {@code install_package} 에서 멈췄고 정의서의 추가 패키지 이름이 로그에 나온다. 12-19 실기(Ubuntu 22.04.5)의 원장
     * 로그가 이 꼴이었다. 미러 불통 같은 일시적 실패도 같은 꼴일 수 있어 재시도는 열어 둔다(HF56 독립 검토).
     */
    PACKAGE_INSTALL_FAILED(Optional.empty()) {
        @Override
        List<String> namesIn(String log, List<String> definitionPackages) {
            if (!INSTALL_PACKAGE_FRAME.matcher(log).find()) {
                return List.of();
            }
            return definitionPackages.stream()
                    .filter(name -> Pattern.compile(BOUNDARY_BEFORE + Pattern.quote(name) + BOUNDARY_AFTER).matcher(log).find())
                    .toList();
        }

        @Override
        String messageOf(String names) {
            return "추가 패키지(" + names + ") 설치에 실패해 OS 설치가 멈췄습니다.";
        }

        /** 재시도가 열려 있어 할 일이 갈린다. 막는 경보가 없으므로 OS 설치 판이 원인 아래 줄에 보인다(디자인 판정). */
        @Override
        public Optional<String> guidance() {
            return Optional.of("정의서의 패키지 이름이 맞으면 다시 시도하고, 틀리면 정의서를 고친 뒤 서버를 회수하고 다시 투입해야 합니다.");
        }
    },
    UNKNOWN(Optional.empty()) {
        @Override
        List<String> namesIn(String log, List<String> definitionPackages) {
            return List.of();
        }

        @Override
        String messageOf(String names) {
            return OsInstallFailure.INSTALLER_ERROR.screenMessage().orElseThrow();
        }
    };

    /** Debian 패키지 이름에 쓰이는 글자 밖에서만 이름으로 본다(vim 이 vim-common 에 걸리지 않게). */
    private static final String NAME_CHAR = "[A-Za-z0-9.+_-]";
    private static final String BOUNDARY_BEFORE = "(?<!" + NAME_CHAR + ")";
    private static final String BOUNDARY_AFTER = "(?!" + NAME_CHAR + ")";
    /** subiquity 의 설치 뒤 단계 프레임. anaconda 의 {@code install_packages} 같은 다른 이름에 걸리지 않게 낱말로 본다. */
    private static final Pattern INSTALL_PACKAGE_FRAME = Pattern.compile("\\binstall_package\\b");

    private final Optional<RetryBlock> retryBlock;

    InstallerErrorCause(Optional<RetryBlock> retryBlock) {
        this.retryBlock = retryBlock;
    }

    /** 이 원인이 로그에서 가리키는 정의서의 추가 패키지 이름들. 맞지 않으면 빈 목록. */
    abstract List<String> namesIn(String log, List<String> definitionPackages);

    /** 원인 문장. 세부 단계 표, 경보 띠, OS 설치 판이 함께 쓴다. names 는 쉼표로 이은 이름들이다. */
    abstract String messageOf(String names);

    /**
     * 원인 아래 줄에 보일 다음 할 일. 원인만 남기는 기록(세부 단계 표)에는 나가지 않는다. 막는 원인은 경보 띠의 막음 사유가 할 일을 말하고,
     * 원인을 모르는 실패는 지금 문장이 할 일을 품고 있어 둘 다 없다.
     */
    public Optional<String> guidance() {
        return Optional.empty();
    }

    /** 이 원인의 실패가 막는 재시도. */
    public Optional<RetryBlock> retryBlock() {
        return retryBlock;
    }

    /** 원장 meta 에 적힌 이름으로 되읽는다. 없거나 모르는 이름(옛 행)이면 UNKNOWN. */
    public static InstallerErrorCause fromMeta(String name) {
        return Arrays.stream(values()).filter(cause -> cause.name().equals(name)).findFirst().orElse(UNKNOWN);
    }

    /**
     * 로그 끝과 그 서버에 할당된 정의서의 추가 패키지 이름으로 원인을 가린다.
     *
     * @param definitionPackages 활성 할당의 OS 설정 추가 패키지(없으면 빈 목록이고, 그러면 언제나 UNKNOWN)
     */
    public static Diagnosis diagnose(String logTail, List<String> definitionPackages) {
        String log = logTail == null ? "" : logTail;
        for (InstallerErrorCause cause : values()) {
            List<String> names = cause.namesIn(log, definitionPackages);
            if (!names.isEmpty() || cause == UNKNOWN) {
                return new Diagnosis(cause, cause.messageOf(String.join(", ", names)), cause.guidance());
            }
        }
        throw new IllegalStateException("UNKNOWN 은 늘 맞는다");
    }

    /** 원인, 원인 문장, 다음 할 일(없으면 empty). */
    public record Diagnosis(InstallerErrorCause cause, String screenMessage, Optional<String> guidance) {
    }
}
