package com.example.serverprovision.provisioning.domain.enums;

import java.util.Arrays;
import java.util.Optional;

/** 의존 규칙의 항이 여럿일 때 잇는 방식(Redfish 의 {@code MapTerms}). */
public enum BiosDependencyCombinator {

	/** 하나라도 참이면 적용한다. */
	OR,
	/** 모두 참이면 적용한다. */
	AND;

	public static Optional<BiosDependencyCombinator> from(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		return Arrays.stream(values()).filter(combinator -> combinator.name().equalsIgnoreCase(raw.trim())).findFirst();
	}
}
