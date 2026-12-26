package com.example.serverprovision.global.exception;

/** DB 가 저장을 거절했고 그 까닭을 운영자가 고칠 수 없다(500). 원인은 로그의 스택에 남는다. */
public class SaveFailedException extends DomainException {

	private static final String NEXT_STEP = " 다시 시도해도 같으면 관리자가 시스템 로그를 확인해야 합니다.";

	/** @param failed 무엇을 하지 못했는지 말하는 문장. 다음에 할 일은 이 예외가 붙인다 */
	public SaveFailedException(String failed, Throwable cause) {
		super(failed + NEXT_STEP, cause);
	}
}
