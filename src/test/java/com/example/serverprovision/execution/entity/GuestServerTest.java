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
}
