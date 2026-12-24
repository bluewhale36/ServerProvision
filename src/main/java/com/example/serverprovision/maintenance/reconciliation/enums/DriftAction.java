package com.example.serverprovision.maintenance.reconciliation.enums;

import com.example.serverprovision.global.security.springsecurity.domain.Role;

import java.util.Collection;
import java.util.Optional;

/** 드리프트 해결 가운데 등급이 필요한 동작과 그 최소 등급, 거절 문구. */
public enum DriftAction {

	/** 내용 변경 수용. 서버에서 바뀐 파일을 정본으로 굳히는 일이라 자원 종류와 무관하게 최고 관리자만 한다. */
	ACCEPT_CONTENT(Role.SUPER_ADMIN, "내용 변경 수용은 최고 관리자만 할 수 있습니다.");

	private final Role minRole;
	private final String deniedMessage;

	DriftAction(Role minRole, String deniedMessage) {
		this.minRole = minRole;
		this.deniedMessage = deniedMessage;
	}

	public String deniedMessage() {
		return deniedMessage;
	}

	/** 등급이 모자라면 그 사유. 화면의 비활성 사유와 서버의 403 이 이 문장을 함께 쓴다. 권한은 펼쳐 저장하므로 최소 등급이 들어 있는지만 본다. */
	public Optional<String> blockReason(Collection<Role> roles) {
		return roles != null && roles.contains(minRole) ? Optional.empty() : Optional.of(deniedMessage);
	}
}
