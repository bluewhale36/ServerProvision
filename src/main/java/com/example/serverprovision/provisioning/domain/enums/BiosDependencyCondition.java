package com.example.serverprovision.provisioning.domain.enums;

import java.util.Arrays;
import java.util.Optional;

/**
 * 의존 규칙의 한 항이 조절 설정의 값을 견주는 방식(Redfish 의 {@code MapFromCondition}).
 * 평가할 수 없는 조건의 항은 규칙에서 빠진다. 잘못 적용해 설정을 숨기는 것보다 보이게 두는 쪽이 안전하다.
 */
public enum BiosDependencyCondition {

	/** 조절 설정의 값이 그 값과 같으면 참. */
	EQU(true),
	/**
	 * 조절 설정의 값이 그 값과 다르면 참. 실제 BIOS 가 이 조건으로 설정을 숨기는지 확인하지 못했고
	 * BMC 의 화면도 적용하지 않아, 실기에서 확인할 때까지 평가하지 않는다(S25-7).
	 */
	NEQ(false);

	private final boolean evaluable;

	BiosDependencyCondition(boolean evaluable) {
		this.evaluable = evaluable;
	}

	public boolean evaluable() {
		return evaluable;
	}

	/** 조건이 적혀 있지 않으면 같음으로 본다. 아는 조건이 아니면 빈 값이다. */
	public static Optional<BiosDependencyCondition> from(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.of(EQU);
		}
		return Arrays.stream(values()).filter(condition -> condition.name().equalsIgnoreCase(raw.trim())).findFirst();
	}
}
