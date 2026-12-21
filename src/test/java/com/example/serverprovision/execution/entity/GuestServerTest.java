package com.example.serverprovision.execution.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GuestServerTest {

    private static GuestServer server(String name, String serialNumber) {
        return GuestServer.builder().id(UUID.randomUUID())
                .systemUUID(UUID.fromString("0f4d2a10-7c1e-4b6a-9d3f-8d709bc972b1"))
                .name(name).serialNumber(serialNumber).build();
    }

    @Test
    @DisplayName("관리 화면의 표기: 이름, 사내 시리얼, systemUUID 의 끝 묶음 순으로 있는 것을 고른다. 빈 글자는 없는 것으로 본다")
    void displayLabel() {
        assertThat(server("srv-01", "SN1").displayLabel()).isEqualTo("srv-01");
        assertThat(server(" ", "SN1").displayLabel()).isEqualTo("SN1");
        assertThat(server(null, "").displayLabel()).isEqualTo("8d709bc972b1");
        assertThat(server(null, null).displayLabel()).isEqualTo("8d709bc972b1");
    }

    @Test
    @DisplayName("HF57 회수하면 게스트 토큰이 함께 없어진다. 이미 회수된 서버를 다시 회수해도 같다")
    void decommission_retiresGuestToken() {
        GuestServer server = GuestServer.builder().id(java.util.UUID.randomUUID()).systemUUID(java.util.UUID.randomUUID()).build();
        server.issueTokenIfAbsent();

        server.decommission(java.time.LocalDateTime.of(2026, 12, 21, 1, 0));
        assertThat(server.getGuestToken()).isNull();

        server.decommission(java.time.LocalDateTime.of(2026, 12, 21, 2, 0));
        assertThat(server.getGuestToken()).isNull();
        assertThat(server.getDecommissionedAt()).isEqualTo(java.time.LocalDateTime.of(2026, 12, 21, 1, 0));
    }

    @Test
    @DisplayName("HF57 없앤 뒤 다시 발급하면 앞 값과 다른 새 토큰이다")
    void retireToken_thenIssue_givesNewValue() {
        GuestServer server = GuestServer.builder().id(java.util.UUID.randomUUID()).systemUUID(java.util.UUID.randomUUID()).build();
        var first = server.issueTokenIfAbsent();

        server.retireToken();
        assertThat(server.getGuestToken()).isNull();

        assertThat(server.issueTokenIfAbsent()).isNotEqualTo(first);
    }
}
