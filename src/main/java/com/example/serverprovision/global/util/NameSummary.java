package com.example.serverprovision.global.util;

import java.util.List;

/** 이름 여럿을 앞의 몇 개와 나머지 수로 줄인다. 예: "MS73-HB1, MS04-CE0 외 3". */
public final class NameSummary {

	private NameSummary() {
	}

	/** @param restUnit 나머지 수 뒤에 붙일 단위. 없으면 빈 문자열 */
	public static String of(List<String> names, int limit, String restUnit) {
		String shown = String.join(", ", names.subList(0, Math.min(limit, names.size())));
		int rest = names.size() - limit;
		return rest > 0 ? shown + " 외 " + rest + restUnit : shown;
	}
}
