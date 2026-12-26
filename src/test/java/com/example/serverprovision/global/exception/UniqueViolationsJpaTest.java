package com.example.serverprovision.global.exception;

import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 실제 DB 가 낸 예외에서도 유일성 위반과 필수 값 누락이 갈리는지 본다. MariaDB 의 예외는 CP5 샌드박스가 본다. */
@DataJpaTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@ActiveProfiles("repo-test")
class UniqueViolationsJpaTest {

	@Autowired OSMetadataRepository repository;

	private DataIntegrityViolationException rejected(OSName name) {
		return catchThrowableOfType(DataIntegrityViolationException.class,
				() -> repository.saveAndFlush(OSMetadata.builder().osName(name).osVersion("9.6").build()));
	}

	@Test
	@DisplayName("같은 OS 버전을 한 번 더 저장하면 중복이다")
	void duplicate() {
		repository.saveAndFlush(OSMetadata.builder().osName(OSName.ROCKY_LINUX_9).osVersion("9.6").build());

		assertThatCode(() -> UniqueViolations.rethrowUnlessDuplicate(rejected(OSName.ROCKY_LINUX_9), "실패")).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("필수 값이 비면 저장 실패다. Hibernate 가 DB 에 보내기 전에 막아도 같다")
	void missingValue() {
		assertThatThrownBy(() -> UniqueViolations.rethrowUnlessDuplicate(rejected(null), "실패")).isInstanceOf(SaveFailedException.class);
	}
}
