package com.example.serverprovision.provisioning.domain;

import com.example.serverprovision.provisioning.domain.enums.BiosDependencyCombinator;
import com.example.serverprovision.provisioning.domain.enums.BiosDependencyCondition;
import com.example.serverprovision.provisioning.domain.enums.RedfishMapToProperty;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;

import java.util.List;

/**
 * 동적 가시성 규칙 1 건. 항들을 {@code combinator} 로 이은 결과가 참이면 {@code toAttribute} 를 숨기거나 회색으로 둔다.
 * 편집 화면의 스크립트가 평가한다. 서버는 이 규칙으로 값을 막지 않는다.
 * 여기 담긴 항은 모두 평가할 수 있는 항이다. 평가할 수 없는 규칙은 파서가 만들지 않는다.
 */
public record BiosDependency(
		BiosAttributeName toAttribute,
		RedfishMapToProperty toProperty,
		BiosDependencyCombinator combinator,
		List<Term> terms
) {

	public BiosDependency {
		terms = List.copyOf(terms);
		if (terms.isEmpty()) {
			throw new IllegalArgumentException("의존 규칙에는 항이 하나 이상 있어야 합니다.");
		}
	}

	/**
	 * 규칙의 한 항. {@code fromValueRaw} 는 bool, int, string 이 섞인 값을 글자로 둔 것이다.
	 */
	public record Term(BiosAttributeName fromAttribute, BiosDependencyCondition condition, String fromValueRaw) {
	}

	/** 항이 하나인 규칙. 결합은 쓰이지 않으므로 OR 로 둔다. */
	public static BiosDependency single(BiosAttributeName to, RedfishMapToProperty property, Term term) {
		return new BiosDependency(to, property, BiosDependencyCombinator.OR, List.of(term));
	}
}
