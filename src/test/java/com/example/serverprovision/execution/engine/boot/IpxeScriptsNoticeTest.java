package com.example.serverprovision.execution.engine.boot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** S23-2-4 — /boot 응답 스크립트에 끼우는 안내 줄과 사유 있는 재시도. */
class IpxeScriptsNoticeTest {

    @Test
    @DisplayName("안내 줄은 #!ipxe 바로 뒤에 들어가고 나머지 줄은 그대로다")
    void withNotice_insertsAfterShebang() {
        String script = IpxeScripts.withNotice("#!ipxe\nkernel x\nboot\n", "hello");

        assertThat(script).isEqualTo("#!ipxe\necho [provision] hello\nkernel x\nboot\n");
    }

    @Test
    @DisplayName("iPXE 스크립트가 아니면 끼우지 않고 거절한다")
    void withNotice_rejectsNonScript() {
        assertThatThrownBy(() -> IpxeScripts.withNotice("kernel x\n", "hello"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("사유 있는 재시도 — 사유 줄과 재진입 chain")
    void retryAfterError_withNotice() {
        String script = IpxeScripts.retryAfterError("board model X is in trash. retrying...", "/api/pxe/v1/boot?a=b");

        assertThat(script).contains("echo [provision] board model X is in trash. retrying...")
                .contains("chain /api/pxe/v1/boot?a=b");
    }
}
