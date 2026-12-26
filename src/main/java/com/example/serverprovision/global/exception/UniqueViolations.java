package com.example.serverprovision.global.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * DB 의 무결성 오류가 유일성 위반인지 가른다. Spring 은 위반의 종류를 나누지 않고 하나의 예외로 준다.
 *
 * <p>제약 이름을 견주지 않는다. 이름이 엔티티, DDL, 서비스에 흩어져 하나만 바뀌어도 판정이 틀어진다.</p>
 */
public final class UniqueViolations {

	private UniqueViolations() {
	}

	/** 유일성 위반이면 그대로 돌아가 부른 쪽이 중복으로 안내하게 한다. 필수 값 누락 같은 나머지는 저장 실패로 던진다. */
	public static void rethrowUnlessDuplicate(DataIntegrityViolationException violation) {
		rethrowUnlessDuplicate(violation, "저장하지 못했습니다.");
	}

	/** @param failed 중복이 아닐 때 무엇을 하지 못했는지 말하는 문장 */
	public static void rethrowUnlessDuplicate(DataIntegrityViolationException violation, String failed) {
		if (!isUnique(violation)) {
			throw new SaveFailedException(failed, violation);
		}
	}

	private static boolean isUnique(Throwable violation) {
		for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintViolationException constraint) {
				return constraint.getKind() == ConstraintKind.UNIQUE;
			}
		}
		return false;
	}
}
