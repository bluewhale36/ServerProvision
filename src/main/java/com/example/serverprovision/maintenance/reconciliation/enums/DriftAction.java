package com.example.serverprovision.maintenance.reconciliation.enums;

import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.security.springsecurity.domain.Role;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/** 드리프트 해결 가운데 등급이 필요한 동작과 그 동작이 닫는 종류, 최소 등급, 거절 문구. */
public enum DriftAction {

	/** 내용 변경 수용. 서버에서 바뀐 파일을 정본으로 굳히는 일이라 자원 종류와 무관하게 최고 관리자만 한다. */
	ACCEPT_CONTENT(DriftKind.HASH_MISMATCH, Role.SUPER_ADMIN, "내용 변경 수용은 최고 관리자만 할 수 있습니다."),

	/**
	 * 마커 서명 재발급. 한 자원의 [해결], [전체 해결], 관리 도구의 일괄 재발급이 함께 쓴다.
	 * 서명 키를 바꾸거나 서버를 옮긴 뒤에 하는 일이고 마커를 믿을 수 있다고 인정하는 일이라 최고 관리자만 한다.
	 */
	REISSUE_SIGNATURE(DriftKind.SIGNATURE_INVALID, Role.SUPER_ADMIN, "마커 서명 재발급은 최고 관리자만 할 수 있습니다.");

	private final DriftKind kind;
	private final Role minRole;
	private final String deniedMessage;

	DriftAction(DriftKind kind, Role minRole, String deniedMessage) {
		this.kind = kind;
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

	/** 그 종류의 드리프트를 닫는 데 등급이 필요하면 그 동작. 등급을 보지 않는 종류는 비어 있다. */
	public static Optional<DriftAction> requiredFor(DriftKind kind) {
		return Arrays.stream(values()).filter(action -> action.kind == kind).findFirst();
	}

	/** 이 등급으로 닫을 수 없는 그 종류의 동작. 닫을 수 있거나 등급을 보지 않는 종류면 비어 있다. */
	public static Optional<DriftAction> deniedFor(DriftKind kind, Collection<Role> roles) {
		return requiredFor(kind).filter(action -> action.blockReason(roles).isPresent());
	}

	/** 이 등급으로 닫을 수 없는 종류와 그 사유. 화면이 종류로 찾아 [해결] 을 비활성과 사유로 막는다. */
	public static Map<DriftKind, String> blockReasons(Collection<Role> roles) {
		Map<DriftKind, String> reasons = new EnumMap<>(DriftKind.class);
		for (DriftAction action : values()) {
			action.blockReason(roles).ifPresent(reason -> reasons.put(action.kind, reason));
		}
		return reasons;
	}
}
