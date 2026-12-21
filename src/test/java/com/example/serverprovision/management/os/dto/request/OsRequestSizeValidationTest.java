package com.example.serverprovision.management.os.dto.request;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HF4-2 (F-6) — OS 도메인 Request 의 문자열 길이 계약 단위 검증.
 *
 * <p>배경 : {@code ISOCreateRequest.description} 에 {@code @Size} 가 없어 1,600자 설명이 검증을 통과한 뒤
 * background 등록 잡의 INSERT 에서 MariaDB 1406(Data too long, VARCHAR(1024)) 으로 실패했다.
 * 앞단 Bean Validation 이 엔티티 {@code @Column(length)} 와 같은 상한으로 즉시 거절하는지를 경계값으로 고정한다.</p>
 */
class OsRequestSizeValidationTest {

	static ValidatorFactory factory;
	static Validator validator;

	@BeforeAll
	static void setUp() {
		factory = Validation.buildDefaultValidatorFactory();
		validator = factory.getValidator();
	}

	@AfterAll
	static void tearDown() {
		factory.close();
	}

	private static String chars(int n) {
		return "가".repeat(n);
	}

	@Test
	@DisplayName("ISOCreateRequest.description 1,025자 → @Size 위반 1건 + 한국어 메시지 (F-6 재현 차단)")
	void isoCreate_descriptionOverLimit_violates() {
		var request = new ISOCreateRequest("/opt/iso/dvd.iso", "dvd.iso", chars(1025), false);

		Set<ConstraintViolation<ISOCreateRequest>> violations = validator.validate(request);

		assertThat(violations).hasSize(1);
		ConstraintViolation<ISOCreateRequest> violation = violations.iterator().next();
		assertThat(violation.getPropertyPath().toString()).isEqualTo("description");
		assertThat(violation.getMessage()).isEqualTo("설명은 1024자 이하로 입력해야 합니다.");
	}

	@Test
	@DisplayName("ISOCreateRequest.description 정확히 1,024자 → 위반 없음 (경계값 = 엔티티 length)")
	void isoCreate_descriptionAtLimit_passes() {
		var request = new ISOCreateRequest("/opt/iso/dvd.iso", "dvd.iso", chars(1024), false);

		assertThat(validator.validate(request)).isEmpty();
	}

	@Test
	@DisplayName("ISOCreateRequest.isoPath 1,025자 → @Size 위반 (iso_path VARCHAR(1024))")
	void isoCreate_isoPathOverLimit_violates() {
		var request = new ISOCreateRequest("/" + chars(1024), "dvd.iso", null, false);

		Set<ConstraintViolation<ISOCreateRequest>> violations = validator.validate(request);

		assertThat(violations).hasSize(1);
		assertThat(violations.iterator().next().getPropertyPath().toString()).isEqualTo("isoPath");
	}

	@Test
	@DisplayName("OSMetadataCreateRequest.osVersion 65자 → @Size 위반 (os_version VARCHAR(64))")
	void osMetadataCreate_osVersionOverLimit_violates() {
		var request = new OSMetadataCreateRequest(
				com.example.serverprovision.management.os.enums.OSName.UBUNTU_24_04, "24.04." + "1".repeat(59), null);   // 길이만 어기게 숫자로 채운다(HF60: 숫자가 아닌 세부 버전은 따로 거절된다)

		Set<ConstraintViolation<OSMetadataCreateRequest>> violations = validator.validate(request);

		assertThat(violations).hasSize(1);
		ConstraintViolation<OSMetadataCreateRequest> violation = violations.iterator().next();
		assertThat(violation.getPropertyPath().toString()).isEqualTo("osVersion");
		assertThat(violation.getMessage()).isEqualTo("OS 버전은 64자 이하로 입력해야 합니다.");
	}

	@Test
	@DisplayName("IsoUploadIntentRequest.isoPath 1,025자 → 핸드셰이크 단계에서 @Size 위반 (업로드 전 선차단)")
	void isoUploadIntent_isoPathOverLimit_violates() {
		var request = new IsoUploadIntentRequest("/" + chars(1024), "dvd.iso", 1024L, false);

		Set<ConstraintViolation<IsoUploadIntentRequest>> violations = validator.validate(request);

		assertThat(violations).hasSize(1);
		assertThat(violations.iterator().next().getPropertyPath().toString()).isEqualTo("isoPath");
	}

	@org.junit.jupiter.api.Test
	@org.junit.jupiter.api.DisplayName("S23-1 — 지원 상수만 받고, 버전은 상수의 메이저와 맞아야 한다(RHEL 은 메이저.세부, Windows Server 2025 는 2025, Ubuntu 는 YY.04 판)")
	void osMetadataCreate_catalogRules() {
		var rocky9 = com.example.serverprovision.management.os.enums.OSName.ROCKY_LINUX_9;
		var rhel10 = com.example.serverprovision.management.os.enums.OSName.RHEL_10;
		var win2025 = com.example.serverprovision.management.os.enums.OSName.WINDOWS_SERVER_2025;
		var ubuntu = com.example.serverprovision.management.os.enums.OSName.UBUNTU_24_04;
		var legacy = com.example.serverprovision.management.os.enums.OSName.CENTOS;
		assertThat(validator.validate(new OSMetadataCreateRequest(rocky9, "9.6", null))).isEmpty();
		assertThat(validator.validate(new OSMetadataCreateRequest(rhel10, "10.0", null))).isEmpty();
		assertThat(validator.validate(new OSMetadataCreateRequest(win2025, "2025", null))).isEmpty();
		assertThat(validator.validate(new OSMetadataCreateRequest(ubuntu, "24.04", null))).isEmpty();
		assertThat(validator.validate(new OSMetadataCreateRequest(rocky9, "10.0", null)))
				.extracting(v -> v.getPropertyPath().toString()).containsExactly("osVersionAccepted");
		assertThat(validator.validate(new OSMetadataCreateRequest(win2025, "2022", null)))
				.extracting(v -> v.getPropertyPath().toString()).containsExactly("osVersionAccepted");
		assertThat(validator.validate(new OSMetadataCreateRequest(ubuntu, "24.10", null)))
				.extracting(v -> v.getPropertyPath().toString()).containsExactly("osVersionAccepted");   // 비 LTS 판(E4-1-c-2)
		assertThat(validator.validate(new OSMetadataCreateRequest(com.example.serverprovision.management.os.enums.OSName.UBUNTU, "24.04", null)))
				.extracting(v -> v.getPropertyPath().toString()).containsExactly("osName");   // 옛 Ubuntu 는 미지원
		assertThat(validator.validate(new OSMetadataCreateRequest(legacy, "7.9", null)))
				.extracting(v -> v.getPropertyPath().toString()).containsExactly("osName");
	}
}
