package com.example.serverprovision.provisioning.domain.vo;

/** 메뉴 XML 의 {@code PageFlags}. 16 진 비트다. 지금 뜻을 아는 비트는 탭 줄에서 숨기라는 0x1 하나다. */
public record BiosPageFlags(int bits) {

	private static final int HIDDEN_FROM_MENU_BAR = 0x1;

	public static final BiosPageFlags NONE = new BiosPageFlags(0);

	/** 비었거나 16 진으로 읽을 수 없으면 표시가 없는 것으로 본다. */
	public static BiosPageFlags of(String hex) {
		if (hex == null || hex.isBlank()) {
			return NONE;
		}
		String digits = hex.trim().toLowerCase().replaceFirst("^0x", "");
		try {
			return new BiosPageFlags(Integer.parseInt(digits, 16));
		} catch (NumberFormatException e) {
			return NONE;
		}
	}

	/** 부모가 없는 화면이어도 탭 줄에 내지 않는다. BMC 의 화면도 이 비트가 선 화면을 탭으로 그리지 않는다. */
	public boolean hiddenFromMenuBar() {
		return (bits & HIDDEN_FROM_MENU_BAR) != 0;
	}
}
