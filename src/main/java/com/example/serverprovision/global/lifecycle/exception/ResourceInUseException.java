package com.example.serverprovision.global.lifecycle.exception;

import com.example.serverprovision.global.exception.ConflictException;

/** 다른 작업이 쓰고 있는 자원의 휴지통 이동을 거절한다. 화면이 같은 사유로 버튼을 먼저 막으므로 직접 보낸 요청이나 경합에서만 난다. */
public class ResourceInUseException extends ConflictException {

	public ResourceInUseException(String reason) {
		super(reason);
	}
}
