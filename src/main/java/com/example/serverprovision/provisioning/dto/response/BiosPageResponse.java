package com.example.serverprovision.provisioning.dto.response;

import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosAttributeControl;
import com.example.serverprovision.provisioning.domain.BiosConditionalInjection;
import com.example.serverprovision.provisioning.domain.BiosControl;
import com.example.serverprovision.provisioning.domain.BiosPage;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.BiosSubmenuControl;

import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 1개 페이지 노드와 문서 순서를 보존한 행 목록. leaf 컨트롤은 레지스트리와 조인해 위젯 행으로,
 * 레지스트리에 없는 orphan 은 방어적으로 건너뛴다 (MS74-HB0 에는 0건).
 */
public record BiosPageResponse(
		String pageId,
		String parentId,
		String title,
		boolean topLevel,
		List<BiosRowResponse> rows,
		List<BiosWidgetRowResponse> appendedRows
) {

	/** 컨트롤도 덧붙인 줄도 없는 화면인가. */
	public boolean hasNoRows() {
		return rows.isEmpty() && appendedRows.isEmpty();
	}

	/**
	 * @param storedValues edit pre-fill 용 저장값 overlay (AttributeName → 폼 문자열). 생성 화면은 빈 맵.
	 */
	public static BiosPageResponse of(BiosPage page, BiosSetupMenu menu, Predicate<BiosAttribute> include,
	                                  Map<BiosAttributeName, String> storedValues) {
		Set<BiosAttributeName> placed = Set.copyOf(page.placedAttributes());
		List<BiosRowResponse> rows = new ArrayList<>(page.controls().size());
		Set<String> injectedOrphans = new HashSet<>(); // 페이지 내 orphan 중복 주입 방지.
		for (BiosControl control : page.controls()) {
			if (control instanceof BiosAttributeControl attributeControl) {
				BiosAttribute attr = menu.registry().get(attributeControl.name());
				if (attr == null || !include.test(attr)) {
					continue; // orphan(레지스트리 부재) 또는 필터 제외(예: 템플릿 편집기의 PASSWORD) — 미표시.
				}
				rows.add(widgetRowOf(attributeControl, attr, placed, storedValues));
				injectConditionalOrphans(rows, attributeControl, menu, placed, injectedOrphans, include, storedValues);
			} else if (control instanceof BiosSubmenuControl submenuControl) {
				rows.add(BiosSubmenuRowResponse.of(submenuControl));
			}
		}
		return new BiosPageResponse(page.pageId().hex(), page.parentId().hex(),
				page.title(), page.isTopLevel(), List.copyOf(rows), appendedRowsOf(page, menu, include, storedValues));
	}

	/**
	 * 메뉴 XML 에 놓인 줄. 조건부 덧붙임의 대상이 조절 설정과 같은 화면에 놓여 있으면 그 줄이 조건부로 움직인다.
	 * 새 줄을 덧붙이면 같은 설정이 한 화면에 둘이 된다.
	 */
	private static BiosWidgetRowResponse widgetRowOf(BiosAttributeControl control, BiosAttribute attr,
	                                                 Set<BiosAttributeName> placed,
	                                                 Map<BiosAttributeName, String> storedValues) {
		String stored = storedValues.get(control.name());
		Optional<BiosConditionalInjection> injection = BiosConditionalInjection.forOrphan(control.name())
				.filter(found -> placed.contains(found.afterAttribute()));
		return injection.map(found -> BiosWidgetRowResponse.conditionalOf(control, attr, stored, found))
				.orElseGet(() -> BiosWidgetRowResponse.of(control, attr, stored));
	}

	/** 메뉴 경로가 이 화면을 가리켜 덧붙인 줄. 화면의 줄 끝에 따로 묶어 보인다. */
	private static List<BiosWidgetRowResponse> appendedRowsOf(BiosPage page, BiosSetupMenu menu,
	                                                          Predicate<BiosAttribute> include,
	                                                          Map<BiosAttributeName, String> storedValues) {
		return page.appended().stream()
				.map(name -> menu.registry().get(name))
				.filter(attr -> attr != null && include.test(attr))
				.map(attr -> BiosWidgetRowResponse.appendedOf(attr, storedValues.get(attr.name())))
				.toList();
	}

	// 예외: controller 위젯 바로 뒤에 조건부 orphan(XML 에 없으나 값에 종속해 활성화되는 속성)을 주입한다.
	// 대상이 이미 이 화면에 놓여 있으면 덧붙이지 않는다(놓인 줄이 조건부로 움직인다).
	private static void injectConditionalOrphans(List<BiosRowResponse> rows, BiosAttributeControl controller,
	                                             BiosSetupMenu menu, Set<BiosAttributeName> placed,
	                                             Set<String> injectedOrphans,
	                                             Predicate<BiosAttribute> include,
	                                             Map<BiosAttributeName, String> storedValues) {
		for (BiosConditionalInjection injection : BiosConditionalInjection.after(controller.name())) {
			BiosAttribute orphan = menu.registry().get(injection.orphanAttribute());
			if (orphan == null || !include.test(orphan) || placed.contains(orphan.name())
					|| !injectedOrphans.add(orphan.name().value())) {
				continue; // 레지스트리에 없거나 필터 제외거나 이 화면에 놓여 있거나 이미 주입됨 → skip.
			}
			rows.add(BiosWidgetRowResponse.conditionalOf(orphan, storedValues.get(injection.orphanAttribute()), injection));
		}
	}
}
