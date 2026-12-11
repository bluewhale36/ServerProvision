package com.example.serverprovision.provisioning.domain.vo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BiosMenuPathTest {

    private final BiosMenuPath path = new BiosMenuPath("./Advanced/CPU Configuration");

    @Test
    @DisplayName("화면 제목의 사슬과 통째로 같아야 그 화면을 가리킨다")
    void pointsAt() {
        assertThat(path.pointsAt("./Advanced/CPU Configuration")).isTrue();
        assertThat(path.pointsAt("./Advanced")).isFalse();
    }

    @Test
    @DisplayName("사슬이 경로의 앞부분이고 바로 뒤가 마디의 경계일 때만 그 화면의 아래다")
    void isUnder() {
        assertThat(path.isUnder("./Advanced")).isTrue();
        assertThat(path.isUnder("./Advanced/CPU")).isFalse();
        assertThat(path.isUnder("./Advanced/CPU Configuration")).isFalse();
    }

    @Test
    @DisplayName("제목에 빗금이 든 화면도 통째로 견주므로 가리킬 수 있다")
    void slashInTitle() {
        BiosMenuPath slashed = new BiosMenuPath("./Chipset/PCH-IO/USB Configuration");
        assertThat(slashed.pointsAt("./Chipset/PCH-IO/USB Configuration")).isTrue();
    }

    @Test
    @DisplayName("빈 경로는 값이 될 수 없고, ofNullable 은 빈 경로를 null 로 돌려준다")
    void blank() {
        assertThatThrownBy(() -> new BiosMenuPath(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(BiosMenuPath.ofNullable(null)).isNull();
        assertThat(BiosMenuPath.ofNullable("  ")).isNull();
        assertThat(BiosMenuPath.ofNullable(" ./Boot ")).isEqualTo(new BiosMenuPath("./Boot"));
    }
}
