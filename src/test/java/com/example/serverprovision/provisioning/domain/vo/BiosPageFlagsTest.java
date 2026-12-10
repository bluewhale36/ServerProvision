package com.example.serverprovision.provisioning.domain.vo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BiosPageFlagsTest {

    @Test
    @DisplayName("0x1 비트가 서면 탭 줄에서 숨긴다. 다른 비트와 함께 서 있어도 같다")
    void hiddenBit() {
        assertThat(BiosPageFlags.of("0x1").hiddenFromMenuBar()).isTrue();
        assertThat(BiosPageFlags.of("0x3").hiddenFromMenuBar()).isTrue();
        assertThat(BiosPageFlags.of("0X11").hiddenFromMenuBar()).isTrue();
    }

    @Test
    @DisplayName("0x1 비트가 없으면 숨기지 않는다")
    void notHidden() {
        assertThat(BiosPageFlags.of("0x0").hiddenFromMenuBar()).isFalse();
        assertThat(BiosPageFlags.of("0x2").hiddenFromMenuBar()).isFalse();
    }

    @Test
    @DisplayName("비었거나 16 진으로 읽을 수 없는 값은 표시가 없는 것으로 본다")
    void unreadable() {
        assertThat(BiosPageFlags.of(null)).isEqualTo(BiosPageFlags.NONE);
        assertThat(BiosPageFlags.of(" ")).isEqualTo(BiosPageFlags.NONE);
        assertThat(BiosPageFlags.of("hidden")).isEqualTo(BiosPageFlags.NONE);
    }
}
