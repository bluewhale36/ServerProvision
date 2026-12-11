package com.example.serverprovision.provisioning.domain;

import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.PageId;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 파싱 완료된 불변 BIOS 셋업 모델 (aggregate root). 4 Platform 병합 결과인 전역 페이지 맵 + 메뉴바 순서 +
 * 레지스트리 맵 + 의존성을 담는다. GET 렌더와 POST 검증의 단일 소스(SSOT) — 같은 레지스트리 맵이 위젯 기본값과
 * 서버 값 인식을 함께 구동하므로 둘이 드리프트할 수 없다.
 *
 * @param menuBarOrder  최상위 탭(PageParentID=0x0) 의 문서 순서
 * @param pages         PageId → 페이지 (문서 순서 보존 LinkedHashMap)
 * @param registry      AttributeName → 속성 메타 — 기본 세팅 값(DefaultValue)의 SSOT (U2-2-2, md 메커니즘 은퇴)
 * @param unplaced      닿는 화면에 놓이지도 덧붙지도 못한 설정. 메뉴 경로가 없거나 가리키는 화면이 메뉴 XML 에 없다
 */
public record BiosSetupMenu(
		String boardKey,
		List<PageId> menuBarOrder,
		Map<PageId, BiosPage> pages,
		Map<BiosAttributeName, BiosAttribute> registry,
		List<BiosDependency> dependencies,
		List<BiosAttributeName> unplaced
) {

	/** 덧붙임을 따지지 않는 메뉴. 자리를 찾지 못한 설정이 없는 것으로 둔다. */
	public BiosSetupMenu(String boardKey, List<PageId> menuBarOrder, Map<PageId, BiosPage> pages,
	                     Map<BiosAttributeName, BiosAttribute> registry, List<BiosDependency> dependencies) {
		this(boardKey, menuBarOrder, pages, registry, dependencies, List.of());
	}

	public Optional<BiosAttribute> attribute(BiosAttributeName name) {
		return Optional.ofNullable(registry.get(name));
	}

	public Optional<BiosPage> page(PageId id) {
		return Optional.ofNullable(pages.get(id));
	}

	/** 메뉴바 탭에 해당하는 페이지들(순서 보존). */
	public List<BiosPage> menuBar() {
		return menuBarOrder.stream()
				.map(pages::get)
				.filter(Objects::nonNull)
				.toList();
	}

	/** 속성 JSON 의 설정이 편집 화면의 어디에 서는지를 센 것. 닿는 화면에 놓인 것, 덧붙인 것, 자리를 찾지 못한 것으로 가른다. */
	public BiosMenuCoverage coverage() {
		Set<BiosAttributeName> placed = pages.values().stream()
				.filter(BiosPage::reachable)
				.flatMap(page -> page.placedAttributes().stream())
				.collect(Collectors.toSet());
		int known = (int) placed.stream().filter(registry::containsKey).count();
		int appended = pages.values().stream().mapToInt(page -> page.appended().size()).sum();
		return new BiosMenuCoverage(known, appended, unplaced.size(), placed.size() - known);
	}
}
