package com.example.serverprovision.provisioning.domain;

import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosPageFlags;
import com.example.serverprovision.provisioning.domain.vo.PageId;

import java.util.List;

/**
 * 1개 페이지 노드. 컨트롤 목록은 XML 문서 순서를 보존한다 (leaf/submenu 가 의미 있게 교차 배치됨).
 *
 * @param appended  메뉴 XML 에는 놓여 있지 않지만 속성 JSON 의 메뉴 경로가 이 화면을 가리켜 덧붙인 설정(속성 JSON 의 순서)
 * @param reachable 탭에서 하위 화면으로 가는 줄을 따라 닿는 화면인가
 */
public record BiosPage(
		PageId pageId,
		PageId parentId,
		String title,
		BiosPageFlags pageFlags,
		List<BiosControl> controls,
		List<BiosAttributeName> appended,
		boolean reachable
) {

	public boolean isTopLevel() {
		return parentId.isRoot();
	}

	/** 탭 줄에 서는 화면인가. 부모가 없고 탭에서 숨기라는 표시가 없어야 한다. */
	public boolean isMenuBarTab() {
		return isTopLevel() && !pageFlags.hiddenFromMenuBar();
	}

	public boolean isEmpty() {
		return controls.isEmpty();
	}

	/** 이 화면에 컨트롤로 놓인 설정의 이름들. */
	public List<BiosAttributeName> placedAttributes() {
		return controls.stream()
				.filter(BiosAttributeControl.class::isInstance)
				.map(control -> ((BiosAttributeControl) control).name())
				.toList();
	}
}
