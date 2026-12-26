package com.example.serverprovision.maintenance.reconciliation.exception;

import com.example.serverprovision.global.exception.DomainException;
import com.example.serverprovision.maintenance.reconciliation.enums.DriftAction;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * 등급이 모자란 사용자의 드리프트 해결. 정상 화면에서는 버튼이 막혀 있어 직접 보낸 요청이나 낡은 화면에서만 난다.
 * 폼 제출에서도 닿으므로 보안 계층이 아니라 도메인 403 으로 둔다.
 */
@ResponseStatus(HttpStatus.FORBIDDEN)
public class DriftAccessDeniedException extends DomainException {

	public DriftAccessDeniedException(DriftAction action) {
		super(action.deniedMessage());
	}
}
