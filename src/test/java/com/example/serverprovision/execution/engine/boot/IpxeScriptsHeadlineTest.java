package com.example.serverprovision.execution.engine.boot;

import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** HF60 — 부팅 응답 로그가 적는 첫 안내 줄. 스크립트가 게스트 콘솔에 처음 찍는 말과 같아야 한다. */
class IpxeScriptsHeadlineTest {

    private static final String REENTRY = "http://pxe/api/pxe/v1/boot?uuid=x";

    @Test
    @DisplayName("대기 스크립트는 첫 안내 줄을 돌려준다")
    void waitingScript_returnsFirstAnnouncement() {
        assertThat(IpxeScripts.headline(IpxeScripts.awaitingIntake(REENTRY)))
                .isEqualTo("diagnosis complete. awaiting assignment (intake hold)...");
        assertThat(IpxeScripts.headline(IpxeScripts.failed(ProvisioningPhaseStep.DIAGNOSTIC_BOOTING, REENTRY)))
                .startsWith("provisioning FAILED at DIAGNOSTIC_BOOTING");
    }

    @Test
    @DisplayName("안내 줄이 없는 종단 스크립트는 첫 명령의 이름을 돌려준다")
    void exitScript_returnsCommandName() {
        assertThat(IpxeScripts.headline(IpxeScripts.completedExit())).isEqualTo("exit");
    }

    @Test
    @DisplayName("안내 줄 없이 인자가 긴 명령으로 시작해도 명령 이름만 돌려준다(인자에 게스트 토큰이 들 수 있다)")
    void commandWithArguments_returnsNameOnly() {
        String script = "#!ipxe\nkernel http://pxe/vmlinuz spv_token=SECRET\nboot\n";

        assertThat(IpxeScripts.headline(script)).isEqualTo("kernel");
    }

    @Test
    @DisplayName("자동 등록 알림을 앞에 붙인 스크립트는 그 알림 줄이 첫 안내다")
    void noticePrefixed_returnsNotice() {
        String withNotice = IpxeScripts.withNotice(IpxeScripts.awaitingIntake(REENTRY),
                IpxeScripts.boardAutoRegisteredNotice("MS99-XX0"));

        assertThat(IpxeScripts.headline(withNotice)).contains("MS99-XX0");
    }
}
