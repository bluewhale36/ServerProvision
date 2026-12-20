package com.example.serverprovision.execution.engine.osinstall;

import com.example.serverprovision.execution.enums.RetryBlock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
}
