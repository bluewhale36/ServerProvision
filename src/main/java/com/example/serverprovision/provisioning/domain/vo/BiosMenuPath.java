package com.example.serverprovision.provisioning.domain.vo;

/**
 * 속성 JSON 이 설정마다 적어 둔 메뉴 경로. {@code ./탭/화면/화면} 꼴이다.
 * 화면 제목에 {@code /} 가 든 것이 있어 마디로 쪼개지 않는다. 화면 제목을 부모의 사슬로 이은 글자와 통째로 견준다.
 */
public record BiosMenuPath(String value) {

	public BiosMenuPath {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("메뉴 경로는 빈 값일 수 없습니다.");
		}
		value = value.trim();
	}

	/** 메뉴 경로가 없는 설정은 null 이다. */
	public static BiosMenuPath ofNullable(String raw) {
		return raw == null || raw.isBlank() ? null : new BiosMenuPath(raw);
	}

	/** 화면 제목의 사슬이 이 경로와 같은가. */
	public boolean pointsAt(String titleChain) {
		return value.equals(titleChain);
	}

	/** 이 경로가 그 화면의 아래를 가리키는가. 사슬이 경로의 앞부분이고 바로 뒤가 마디의 경계다. */
	public boolean isUnder(String titleChain) {
		return value.startsWith(titleChain + "/");
	}
}
