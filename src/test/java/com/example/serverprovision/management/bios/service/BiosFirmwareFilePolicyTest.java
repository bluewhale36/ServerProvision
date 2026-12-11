package com.example.serverprovision.management.bios.service;

import com.example.serverprovision.management.common.firmware.exception.FirmwareFilePolicyMissingException;
import com.example.serverprovision.management.common.firmware.exception.InvalidFirmwareFileException;
import com.example.serverprovision.management.bios.firmware.GigabyteFirmwareFilePolicyStrategy;
import com.example.serverprovision.management.board.enums.Vendor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * R12-1 — vendor 매칭 dispatcher 단위 테스트. 정책 본문은 전략 테스트가 검증하고,
 * 여기서는 매칭 · 누락 감지 · 뷰 파생 문자열을 본다.
 */
class BiosFirmwareFilePolicyTest {

    private final BiosFirmwareFilePolicy policy = new BiosFirmwareFilePolicy(List.of(
            new GigabyteFirmwareFilePolicyStrategy()
    ));

    @Test
    @DisplayName("GIGABYTE 는 .RBU 만 받는다(제조사 목록은 S23-2-3 부터 GIGABYTE 하나)")
    void gigabyteOnlyRbu() {
        assertThatThrownBy(() -> policy.assertAllowed(Vendor.GIGABYTE, "bios.cap", "firmwareFile"))
                .isInstanceOf(InvalidFirmwareFileException.class);
        assertThatCode(() -> policy.assertAllowed(Vendor.GIGABYTE, "image.RBU", "firmwareFile"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("전략 누락 : 매칭 구현체 없으면 FirmwareFilePolicyMissingException (개발 규칙 가드)")
    void missingStrategy_throws() {
        BiosFirmwareFilePolicy empty = new BiosFirmwareFilePolicy(List.of());
        assertThatThrownBy(() -> empty.assertAllowed(Vendor.GIGABYTE, "image.RBU", "firmwareFile"))
                .isInstanceOf(FirmwareFilePolicyMissingException.class)
                .hasMessageContaining("Gigabyte BIOS 펌웨어");
    }

    @Test
    @DisplayName("뷰 파생 : accept 속성은 소문자 · 대문자 두 표기")
    void viewDerivations() {
        assertThat(policy.acceptAttribute(Vendor.GIGABYTE)).isEqualTo(".rbu,.RBU");
        assertThat(policy.allowedExtensionsCsv(Vendor.GIGABYTE)).isEqualTo("rbu");
        assertThat(policy.forbiddenNamesCsv(Vendor.GIGABYTE)).isEqualTo("PFR1.RBU,PFR2.RBU");
        assertThat(policy.invalidExtensionMessage(Vendor.GIGABYTE)).contains(".RBU");

    }
}
