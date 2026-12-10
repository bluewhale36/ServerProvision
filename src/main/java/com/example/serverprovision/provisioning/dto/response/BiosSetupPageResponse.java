package com.example.serverprovision.provisioning.dto.response;

import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * BIOS 셋업 전체 화면 뷰모델: 보드 + 메뉴바 + 모든 페이지(클라이언트 토글) + 의존성(클라이언트 동적 가시성용).
 */
public record BiosSetupPageResponse(
		String boardKey,
		List<BiosMenuTabResponse> menuBar,
		List<BiosPageResponse> pages,
		List<DependencyView> dependencies
) {

	/** 화면에 선택 칸이 놓인 속성의 이름들. 복제가 원본의 값을 채울 수 있는 속성인지 볼 때 쓴다. */
	public Set<String> widgetAttributeNames() {
		return pages.stream()
				.flatMap(page -> Stream.concat(page.rows().stream(), page.appendedRows().stream()))
				.filter(BiosWidgetRowResponse.class::isInstance)
				.map(row -> ((BiosWidgetRowResponse) row).attributeName())
				.collect(Collectors.toUnmodifiableSet());
	}

	/**
	 * 편집 화면의 스크립트가 평가하는 의존 규칙. 항들을 {@code combinator}(OR, AND)로 이은 결과가 참이면
	 * {@code toAttribute} 에 {@code toProperty}(HIDDEN, GRAYOUT)를 적용한다.
	 */
	public record DependencyView(String toAttribute, String toProperty, String combinator, List<TermView> terms) {
	}

	/** 규칙의 한 항. {@code condition} 은 EQU 처럼 조건의 이름이다. */
	public record TermView(String fromAttribute, String condition, String fromValue) {
	}

	/**
	 * 메뉴를 화면 뷰모델로 만든다.
	 *
	 * @param include      화면에 낼 속성. 템플릿 편집 화면은 {@code templatable()} 로 비밀번호 선택 칸을 뺀다
	 * @param storedValues 선택 칸에 채울 값. 수정은 저장한 값, 복제는 원본에서 옮긴 값이고 작성은 비어 있다. 기준선은 바꾸지 않는다
	 */
	public static BiosSetupPageResponse of(BiosSetupMenu menu, Predicate<BiosAttribute> include,
	                                       Map<BiosAttributeName, String> storedValues) {
		List<BiosMenuTabResponse> tabs = menu.menuBar().stream()
				.map(p -> new BiosMenuTabResponse(p.pageId().hex(), p.title()))
				.toList();
		List<BiosPageResponse> pages = menu.pages().values().stream()
				.map(p -> BiosPageResponse.of(p, menu, include, storedValues))
				.toList();
		List<DependencyView> deps = menu.dependencies().stream()
				.map(d -> new DependencyView(
						d.toAttribute().value(),
						d.toProperty().name(),
						d.combinator().name(),
						d.terms().stream()
								.map(term -> new TermView(term.fromAttribute().value(), term.condition().name(),
										term.fromValueRaw()))
								.toList()))
				.toList();
		return new BiosSetupPageResponse(menu.boardKey(), tabs, pages, deps);
	}
}
