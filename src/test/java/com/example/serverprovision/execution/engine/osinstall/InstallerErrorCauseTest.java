package com.example.serverprovision.execution.engine.osinstall;

import com.example.serverprovision.execution.enums.RetryBlock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** HF56 — 설치 프로그램 오류 보고의 로그 끝에서 원인을 가린다. 재시도는 정의서 탓이 확실할 때만 막는다. */
class InstallerErrorCauseTest {

    /** 12-19 실기 원장 로그의 꼴(subiquity traceback, 설치 뒤 단계 install_package). 값은 만든 것이다. */
    private static final String SUBIQUITY_TAIL = "File \"/snap/subiquity/x/subiquity/server/controllers/install.py\", line 166,"
            + " in decorated_async  return await meth(self, **kw)  File \"…/install.py\", line 660, in postinstall"
            + "  await self.install_package(context=context, package=\"no-such-pkg-test\")";

    @Test
    @DisplayName("apt 의 '없는 이름' 문장에 정의서 패키지 이름이 나오면 MISSING_PACKAGE, 재시도 막음")
    void aptMissing_blocks() {
        InstallerErrorCause.Diagnosis d = InstallerErrorCause.diagnose(
                "E: Unable to locate package foo-bar E: Package 'baz' has no installation candidate", List.of("foo-bar", "baz", "vim"));
        assertThat(d.cause()).isEqualTo(InstallerErrorCause.MISSING_PACKAGE);
        assertThat(d.screenMessage()).isEqualTo("추가 패키지(foo-bar, baz)를 찾지 못해 설치가 멈췄습니다.");
        assertThat(d.cause().retryBlock()).contains(RetryBlock.OS_INSTALL_DEFINITION);
        assertThat(d.guidance()).isEmpty();
    }

    @Test
    @DisplayName("apt 문장의 이름이 정의서 패키지가 아니면(설치 프로그램 자체의 패키지) 정의서 탓이 아니다")
    void aptMissing_notDefinitionPackage() {
        assertThat(InstallerErrorCause.diagnose("E: Unable to locate package linux-firmware", List.of("vim")).cause())
                .isEqualTo(InstallerErrorCause.UNKNOWN);
    }

    @Test
    @DisplayName("install_package 프레임 + 정의서 이름(실기 꼴)은 PACKAGE_INSTALL_FAILED: 원인 문장은 보이되 일시적 실패일 수 있어 재시도는 연다")
    void installPackageFrame_doesNotBlock() {
        InstallerErrorCause.Diagnosis d = InstallerErrorCause.diagnose(SUBIQUITY_TAIL, List.of("vim", "no-such-pkg-test"));
        assertThat(d.cause()).isEqualTo(InstallerErrorCause.PACKAGE_INSTALL_FAILED);
        assertThat(d.screenMessage()).isEqualTo("추가 패키지(no-such-pkg-test) 설치에 실패해 OS 설치가 멈췄습니다.");
        assertThat(d.guidance()).contains("정의서의 패키지 이름이 맞으면 다시 시도하고, 틀리면 정의서를 고친 뒤 서버를 회수하고 다시 투입해야 합니다.");
        assertThat(d.cause().retryBlock()).isEmpty();
        // 미러 불통 같은 일시 실패도 같은 꼴이다. 막지 않으므로 재시도로 풀 수 있다.
        assertThat(InstallerErrorCause.diagnose("install_package failed: Temporary failure resolving 'archive.ubuntu.com' nginx",
                List.of("nginx")).cause().retryBlock()).isEmpty();
    }

    @Test
    @DisplayName("이름은 낱말로만 본다(vim 은 vim-common 에 걸리지 않는다), 프레임도 낱말로만 본다(anaconda 의 install_packages 는 아니다)")
    void boundaries() {
        assertThat(InstallerErrorCause.diagnose("install_package failed for vim-common", List.of("vim")).cause())
                .isEqualTo(InstallerErrorCause.UNKNOWN);
        assertThat(InstallerErrorCause.diagnose("dnf_manager.install_packages failed tmux", List.of("tmux")).cause())
                .isEqualTo(InstallerErrorCause.UNKNOWN);
    }

    @Test
    @DisplayName("분류하지 못하면 UNKNOWN: 지금 일반 문장, 재시도 열림. 정의서 목록이 비면 언제나 UNKNOWN")
    void unknown() {
        InstallerErrorCause.Diagnosis d = InstallerErrorCause.diagnose("curtin: disk not found vim", List.of("vim"));
        assertThat(d.cause()).isEqualTo(InstallerErrorCause.UNKNOWN);
        assertThat(d.screenMessage()).isEqualTo("설치 프로그램이 오류로 멈췄습니다. 서버의 설치 로그를 확인해야 합니다.");
        assertThat(d.cause().retryBlock()).isEmpty();
        assertThat(InstallerErrorCause.diagnose(SUBIQUITY_TAIL, List.of()).cause()).isEqualTo(InstallerErrorCause.UNKNOWN);
        assertThat(InstallerErrorCause.diagnose(null, List.of("vim")).cause()).isEqualTo(InstallerErrorCause.UNKNOWN);
        assertThat(InstallerErrorCause.fromMeta(null)).isEqualTo(InstallerErrorCause.UNKNOWN);
        assertThat(InstallerErrorCause.fromMeta("PACKAGE_INSTALL_FAILED")).isEqualTo(InstallerErrorCause.PACKAGE_INSTALL_FAILED);
    }

    /** HF62 실제 설치(무입력, 디스크보다 큰 고정 파티션)에서 받은 로그를 새 순서로 보고 스크립트에 돌린 꼴 그대로. */
    private static String realRhelTail(String fixture) throws IOException {
        try (InputStream in = InstallerErrorCauseTest.class.getResourceAsStream("/installer-logs/" + fixture)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"rhel88-incomplete-destination.txt", "rhel97-incomplete-destination.txt", "rhel100-incomplete-destination.txt"})
    @DisplayName("실제 설치의 로그 끝: 디스크 항목이 비면 SETTINGS_INCOMPLETE, 정의서의 말로 보이고 재시도 막음(HF62)")
    void realRhel_destinationIncomplete_blocks(String fixture) throws IOException {
        InstallerErrorCause.Diagnosis d = InstallerErrorCause.diagnose(realRhelTail(fixture), List.of());
        assertThat(d.cause()).isEqualTo(InstallerErrorCause.SETTINGS_INCOMPLETE);
        assertThat(d.screenMessage()).isEqualTo("정의서의 설치 설정 가운데 이 서버에 적용할 수 없는 항목(디스크와 파티션)이 있어 설치가 멈췄습니다.");
        assertThat(d.cause().retryBlock()).contains(RetryBlock.OS_INSTALL_DEFINITION);
        assertThat(d.guidance()).isEmpty();
    }

    @Test
    @DisplayName("항목 여럿은 쉼표로 잇고 대소문자를 가리지 않는다. 모르는 제목만 있으면 괄호 없이 쓴다")
    void incomplete_severalAndUnknown() {
        String several = "05:10:00,921 ERR ui.tui.hubs.summary: CmdlineError: The following mandatory spokes are not completed:"
                + " Installation Destination Software selection Root password 05:10:00,923 DBG simpleline: x";
        assertThat(InstallerErrorCause.diagnose(several, List.of()).screenMessage())
                .isEqualTo("정의서의 설치 설정 가운데 이 서버에 적용할 수 없는 항목(디스크와 파티션, 패키지 선택, root 비밀번호)이 있어 설치가 멈췄습니다.");
        InstallerErrorCause.Diagnosis unknown = InstallerErrorCause.diagnose(
                "CmdlineError: The following mandatory spokes are not completed: Time settings 05:10:00,923 DBG", List.of());
        assertThat(unknown.cause()).isEqualTo(InstallerErrorCause.SETTINGS_INCOMPLETE);
        assertThat(unknown.screenMessage()).isEqualTo("정의서의 설치 설정 가운데 이 서버에 적용할 수 없는 항목이 있어 설치가 멈췄습니다.");
    }

    @Test
    @DisplayName("설치 원본이 비면 INSTALL_SOURCE_INCOMPLETE: 다른 항목과 함께여도 원본이 먼저이고 재시도는 연다")
    void sourceIncomplete_doesNotBlock() {
        InstallerErrorCause.Diagnosis d = InstallerErrorCause.diagnose(
                "CmdlineError: The following mandatory spokes are not completed: Installation source Software selection"
                        + " 05:10:00,923 DBG", List.of("vim"));
        assertThat(d.cause()).isEqualTo(InstallerErrorCause.INSTALL_SOURCE_INCOMPLETE);
        assertThat(d.screenMessage()).isEqualTo("설치 원본을 읽지 못해 설치가 멈췄습니다.");
        assertThat(d.guidance()).contains("OS 버전 화면에서 그 ISO 의 상태를 확인한 뒤 다시 시도해야 합니다.");
        assertThat(d.cause().retryBlock()).isEmpty();
    }

    @Test
    @DisplayName("항목 목록은 다음 로그 줄의 시각에서 끝난다(뒤 줄의 낱말을 항목으로 읽지 않는다)")
    void incomplete_listEndsAtNextLine() {
        String tail = "CmdlineError: The following mandatory spokes are not completed: Root password"
                + " 05:10:02,660 DBG exception: Installation Destination mentioned later";
        assertThat(InstallerErrorCause.diagnose(tail, List.of()).screenMessage())
                .isEqualTo("정의서의 설치 설정 가운데 이 서버에 적용할 수 없는 항목(root 비밀번호)이 있어 설치가 멈췄습니다.");
    }
}
