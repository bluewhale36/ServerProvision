package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E2-2 D-5 — 펌웨어 파일을 BMC 에게 내주는 일회용 URL. <b>일회용이라는 말이 지켜지는지</b>가 요점이다
 * (CP5 F-3 — 굽기가 끝난 뒤에도 URL 이 살아 있었다).
 */
class FirmwareImageTokenRegistryTest {

    private static final UUID GUEST = UUID.randomUUID();
    private final FirmwareImageTokenRegistry registry = new FirmwareImageTokenRegistry("http://server:7798/");

    @Test
    @DisplayName("발급한 토큰으로 파일을 찾고, URL 은 게스트 자산과 같은 원천을 쓴다")
    void issueAndResolve() {
        UUID token = registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/image.RBU"));

        assertThat(registry.resolve(token)).contains(Path.of("/opt/fw/image.RBU"));
        assertThat(registry.urlFor(token))
                .isEqualTo("http://server:7798/api/pxe/v1/firmware/" + token + "/image.RBU");   // 파일명 = AMI 형식 판별(2026-08-25 실기)
    }

    @Test
    @DisplayName("미발급 · 회수된 토큰의 URL 요청은 집행 흐름 버그다 — 임의 파일명으로 흡수하지 않는다")
    void urlFor_unknownToken_throws() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> registry.urlFor(UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("굽기가 끝나면 회수한다 — URL 은 로그에 평문으로 남으므로 필요가 끝나면 죽어야 한다")
    void revokeClosesTheDoor() {
        UUID token = registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/image.RBU"));

        registry.revoke(GUEST, FirmwareAxis.BIOS);

        assertThat(registry.resolve(token)).isEmpty();
    }

    @Test
    @DisplayName("같은 축을 다시 구우면 앞의 토큰은 그 자리에서 죽는다(재시도가 옛 URL 을 살려 두지 않게)")
    void reissueKillsPrevious() {
        UUID first = registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/old.RBU"));
        UUID second = registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/new.RBU"));

        assertThat(registry.resolve(first)).isEmpty();
        assertThat(registry.resolve(second)).contains(Path.of("/opt/fw/new.RBU"));
    }

    @Test
    @DisplayName("축이 다르면 서로의 토큰을 건드리지 않는다 — 두 축은 따로 굽고 따로 끝난다")
    void axesAreIndependent() {
        UUID bios = registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/bios.RBU"));
        UUID bmc = registry.issue(GUEST, FirmwareAxis.BMC, Path.of("/opt/fw/bmc.ima_enc"));

        registry.revoke(GUEST, FirmwareAxis.BIOS);

        assertThat(registry.resolve(bios)).isEmpty();
        assertThat(registry.resolve(bmc)).contains(Path.of("/opt/fw/bmc.ima_enc"));
    }

    @Test
    @DisplayName("BMC 가 이미지를 요청하면 당겨 갔다고 기억한다. 요청 전은 발급됨, 발급 전과 거둔 뒤는 토큰 없음이다")
    void pullIsRemembered() {
        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.NO_TOKEN);

        UUID token = registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/image.RBU"));
        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.ISSUED);
        // 파일을 찾기만 한 것은 당겨 간 것이 아니다.
        registry.resolve(token);
        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.ISSUED);

        assertThat(registry.pull(token)).contains(Path.of("/opt/fw/image.RBU"));
        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.PULLED);
        // 다른 펌웨어의 기억과 섞이지 않는다.
        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BMC)).isEqualTo(ImagePullState.NO_TOKEN);

        registry.revoke(GUEST, FirmwareAxis.BIOS);
        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.NO_TOKEN);
        assertThat(registry.pull(token)).isEmpty();
    }

    @Test
    @DisplayName("다시 구우려고 토큰을 새로 내면 앞 토큰의 당겨 간 기억은 따라오지 않는다")
    void reissueForgetsThePreviousPull() {
        UUID first = registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/image.RBU"));
        registry.pull(first);

        registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/image.RBU"));

        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.ISSUED);
        assertThat(registry.pull(first)).isEmpty();
        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.ISSUED);
    }

    @Test
    @DisplayName("당겨 간 적이 없으면 확인과 함께 토큰을 거둔다. 그 뒤의 요청은 이미지를 받지 못한다")
    void revokeIfNeverPulled_revokesAnUntouchedToken() {
        UUID token = registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/image.RBU"));

        assertThat(registry.revokeIfNeverPulled(GUEST, FirmwareAxis.BIOS)).isTrue();

        assertThat(registry.pull(token)).isEmpty();
        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.NO_TOKEN);
        // 두 번 묻는다고 참이 되지 않는다. 토큰이 없으면 증거가 없다.
        assertThat(registry.revokeIfNeverPulled(GUEST, FirmwareAxis.BIOS)).isFalse();
    }

    @Test
    @DisplayName("BMC 가 이미 당겨 갔으면 거두지 않고 거짓을 준다. 발급한 적이 없어도 거짓이다")
    void revokeIfNeverPulled_keepsAPulledToken() {
        assertThat(registry.revokeIfNeverPulled(GUEST, FirmwareAxis.BIOS)).isFalse();

        UUID token = registry.issue(GUEST, FirmwareAxis.BIOS, Path.of("/opt/fw/image.RBU"));
        registry.pull(token);

        assertThat(registry.revokeIfNeverPulled(GUEST, FirmwareAxis.BIOS)).isFalse();
        // 굽는 중일 수 있다. 전송이 끊겨 BMC 가 다시 당길 때도 받을 수 있어야 한다.
        assertThat(registry.pull(token)).contains(Path.of("/opt/fw/image.RBU"));
        assertThat(registry.pullStateOf(GUEST, FirmwareAxis.BIOS)).isEqualTo(ImagePullState.PULLED);
    }

    @Test
    @DisplayName("당겨 간 적이 없다는 답은 토큰이 살아 있을 때만 참이다. 토큰의 기억이 없으면 증거로 쓰지 않는다")
    void neverPulledNeedsALiveToken() {
        assertThat(ImagePullState.ISSUED.neverPulled()).isTrue();
        assertThat(ImagePullState.PULLED.neverPulled()).isFalse();
        assertThat(ImagePullState.NO_TOKEN.neverPulled()).isFalse();
    }
}
