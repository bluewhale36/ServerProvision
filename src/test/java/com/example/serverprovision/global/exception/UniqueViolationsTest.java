package com.example.serverprovision.global.exception;

import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataIntegrityViolationException;

import static com.example.serverprovision.support.IntegrityViolationFixtures.violation;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 유일성 위반만 중복으로 넘기고 나머지는 저장 실패로 던진다. */
class UniqueViolationsTest {

	@Test
	@DisplayName("유일성 위반이면 던지지 않는다")
	void unique() {
		assertThatCode(() -> UniqueViolations.rethrowUnlessDuplicate(violation(ConstraintKind.UNIQUE), "하지 못했습니다.")).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@EnumSource(value = ConstraintKind.class, mode = EnumSource.Mode.EXCLUDE, names = "UNIQUE")
	@DisplayName("그 밖의 위반은 받은 문장과 원인을 담아 저장 실패로 던진다")
	void others(ConstraintKind kind) {
		DataIntegrityViolationException violation = violation(kind);

		assertThatThrownBy(() -> UniqueViolations.rethrowUnlessDuplicate(violation, "하지 못했습니다."))
				.isInstanceOf(SaveFailedException.class).hasMessage("하지 못했습니다. 다시 시도해도 같으면 관리자가 시스템 로그를 확인해야 합니다.").hasCause(violation);
	}

	@Test
	@DisplayName("종류를 알 수 없으면 중복이라고 말하지 않는다. 값이 열보다 길어 난 오류가 이 꼴이다")
	void unknown() {
		assertThatThrownBy(() -> UniqueViolations.rethrowUnlessDuplicate(new DataIntegrityViolationException("Data too long"), "하지 못했습니다."))
				.isInstanceOf(SaveFailedException.class);
	}
}
