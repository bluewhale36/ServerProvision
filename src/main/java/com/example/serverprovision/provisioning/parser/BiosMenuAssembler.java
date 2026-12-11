package com.example.serverprovision.provisioning.parser;

import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosAttributeControl;
import com.example.serverprovision.provisioning.domain.BiosConditionalInjection;
import com.example.serverprovision.provisioning.domain.BiosControl;
import com.example.serverprovision.provisioning.domain.BiosPage;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.BiosSubmenuControl;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosMenuPath;
import com.example.serverprovision.provisioning.domain.vo.BiosPageFlags;
import com.example.serverprovision.provisioning.domain.vo.PageId;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser.ParsedRegistry;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser.RawControl;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser.RawPage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 메뉴 XML 에서 읽은 화면들과 속성 JSON 을 편집 화면의 메뉴 모델로 짠다.
 * 탭을 고르고, 같은 제목의 형제 화면을 합치고, 탭에서 닿는 화면을 세고,
 * 닿는 화면에 놓이지 않은 설정을 메뉴 경로가 가리키는 화면에 덧붙인다(S25-7).
 */
final class BiosMenuAssembler {

	private final Map<PageId, RawPage> rawPages;
	private final ParsedRegistry registry;
	private final Map<PageId, List<RawControl>> controls;
	private final Set<PageId> reachable;

	BiosMenuAssembler(Map<PageId, RawPage> rawPages, ParsedRegistry registry) {
		this.rawPages = rawPages;
		this.registry = registry;
		this.controls = mergeSiblings();
		this.reachable = reachablePages();
	}

	BiosSetupMenu assemble(String boardKey) {
		Map<PageId, List<BiosAttributeName>> appended = new LinkedHashMap<>();
		List<BiosAttributeName> unplaced = new ArrayList<>();
		placeLeftovers(appended, unplaced);
		Map<PageId, BiosPage> pages = new LinkedHashMap<>();
		for (RawPage raw : rawPages.values()) {
			pages.put(raw.id(), new BiosPage(raw.id(), raw.parent(), raw.title(), BiosPageFlags.of(raw.flags()),
					domainControls(raw), List.copyOf(appended.getOrDefault(raw.id(), List.of())),
					reachable.contains(raw.id())));
		}
		return new BiosSetupMenu(boardKey, menuBar(), Collections.unmodifiableMap(pages),
				registry.attributes(), registry.dependencies(), List.copyOf(unplaced));
	}

	/** 탭은 부모가 없고 탭에서 숨기라는 표시가 없는 화면이다(문서 순서). */
	private List<PageId> menuBar() {
		return rawPages.values().stream()
				.filter(page -> page.parent().isRoot() && !BiosPageFlags.of(page.flags()).hiddenFromMenuBar())
				.map(RawPage::id)
				.toList();
	}

	/**
	 * 하위 화면으로 가는 줄이 가리키는 화면은, 같은 부모와 같은 제목을 가진 형제 가운데 아무 줄도 가리키지 않는 화면의
	 * 컨트롤을 이어 받는다. BIOS 가 한 화면의 내용을 여러 화면에 나눠 적어 둔 경우다(Trusted Computing). 같은 설정은 한 번만 둔다.
	 */
	private Map<PageId, List<RawControl>> mergeSiblings() {
		Set<PageId> targeted = rawPages.values().stream()
				.flatMap(page -> page.controls().stream())
				.filter(control -> control.submenu() && control.dest() != null)
				.map(RawControl::dest)
				.collect(Collectors.toSet());
		Map<String, List<RawPage>> groups = rawPages.values().stream()
				.collect(Collectors.groupingBy(BiosMenuAssembler::siblingGroupKey, LinkedHashMap::new, Collectors.toList()));
		Map<PageId, List<RawControl>> merged = new LinkedHashMap<>();
		for (RawPage page : rawPages.values()) {
			List<RawControl> own = new ArrayList<>(page.controls());
			if (targeted.contains(page.id())) {
				groups.get(siblingGroupKey(page)).stream()
						.filter(sibling -> !targeted.contains(sibling.id()))
						.forEach(sibling -> own.addAll(sibling.controls()));
			}
			merged.put(page.id(), withoutRepeats(own));
		}
		return merged;
	}

	private static List<RawControl> withoutRepeats(List<RawControl> all) {
		Set<Object> seen = new HashSet<>();
		return all.stream()
				.filter(control -> seen.add(control.submenu() ? control : control.attributeName()))
				.toList();
	}

	private static String siblingGroupKey(RawPage page) {
		return page.parent().hex() + ' ' + (page.title() == null ? "" : page.title());
	}

	private boolean navigable(RawPage from, RawControl submenu) {
		return submenu.dest() != null && rawPages.containsKey(submenu.dest()) && !submenu.dest().equals(from.id());
	}

	/** 탭에서 하위 화면으로 가는 줄을 따라 닿는 화면들. */
	private Set<PageId> reachablePages() {
		Set<PageId> found = new HashSet<>(menuBar());
		Deque<PageId> queue = new ArrayDeque<>(found);
		while (!queue.isEmpty()) {
			RawPage page = rawPages.get(queue.poll());
			controls.get(page.id()).stream()
					.filter(control -> control.submenu() && navigable(page, control))
					.map(RawControl::dest)
					.filter(found::add)
					.forEach(queue::add);
		}
		return found;
	}

	/**
	 * 닿는 화면에 컨트롤이 없는 설정을 메뉴 경로가 가리키는 화면에 덧붙인다. 조건부로 덧붙을 설정은 건드리지 않는다.
	 * 메뉴 경로가 없거나 가리키는 화면을 찾지 못한 설정은 자리를 찾지 못한 것으로 남긴다.
	 */
	private void placeLeftovers(Map<PageId, List<BiosAttributeName>> appended, List<BiosAttributeName> unplaced) {
		Set<String> placed = reachable.stream()
				.flatMap(id -> controls.get(id).stream())
				.filter(control -> !control.submenu())
				.map(RawControl::attributeName)
				.collect(Collectors.toSet());
		Map<PageId, String> chains = titleChains();
		for (BiosAttribute attribute : registry.attributes().values()) {
			BiosAttributeName name = attribute.name();
			if (placed.contains(name.value()) || injectedAfterPlacedController(name, placed)) {
				continue;
			}
			Optional<PageId> target = Optional.ofNullable(attribute.menuPath()).flatMap(path -> pageFor(path, chains));
			if (target.isPresent()) {
				appended.computeIfAbsent(target.get(), id -> new ArrayList<>()).add(name);
			} else {
				unplaced.add(name);
			}
		}
	}

	/** 조절 설정이 닿는 화면에 놓여 있어 그 뒤에 조건부로 덧붙을 설정인가. 그런 설정을 여기서 또 덧붙이면 둘이 된다. */
	private static boolean injectedAfterPlacedController(BiosAttributeName name, Set<String> placed) {
		return BiosConditionalInjection.forOrphan(name)
				.filter(injection -> placed.contains(injection.afterAttribute().value()))
				.isPresent();
	}

	/** 메뉴 경로와 제목의 사슬이 같은 닿는 화면. 없으면 경로의 앞부분과 사슬이 같은 화면 가운데 가장 깊은 것. 문서 순서가 먼저다. */
	private Optional<PageId> pageFor(BiosMenuPath path, Map<PageId, String> chains) {
		List<Map.Entry<PageId, String>> candidates = chains.entrySet().stream()
				.filter(entry -> reachable.contains(entry.getKey()))
				.toList();
		Optional<PageId> exact = candidates.stream()
				.filter(entry -> path.pointsAt(entry.getValue()))
				.map(Map.Entry::getKey)
				.findFirst();
		return exact.or(() -> candidates.stream()
				.filter(entry -> path.isUnder(entry.getValue()))
				.max(Comparator.comparingInt(entry -> entry.getValue().length()))
				.map(Map.Entry::getKey));
	}

	/** 화면마다 제목을 부모의 사슬로 이은 글자({@code ./탭/화면}). 부모가 메뉴 XML 에 없는 화면은 뺀다. */
	private Map<PageId, String> titleChains() {
		Map<PageId, String> chains = new LinkedHashMap<>();
		for (RawPage page : rawPages.values()) {
			titleChainOf(page).ifPresent(chain -> chains.put(page.id(), chain));
		}
		return chains;
	}

	private Optional<String> titleChainOf(RawPage page) {
		List<String> titles = new ArrayList<>();
		RawPage current = page;
		// 부모의 고리가 있는 자료에서 멈추지 않게 화면 수만큼만 거슬러 오른다.
		for (int depth = 0; depth <= rawPages.size(); depth++) {
			titles.addFirst(current.title() == null ? "" : current.title());
			if (current.parent().isRoot()) {
				return Optional.of("./" + String.join("/", titles));
			}
			current = rawPages.get(current.parent());
			if (current == null) {
				return Optional.empty();
			}
		}
		return Optional.empty();
	}

	private List<BiosControl> domainControls(RawPage page) {
		List<BiosControl> built = new ArrayList<>();
		for (RawControl control : controls.get(page.id())) {
			if (control.submenu()) {
				built.add(new BiosSubmenuControl(control.dest() != null ? control.dest() : PageId.ROOT,
						control.label(), control.help(), control.refGuid(), control.complex(), navigable(page, control)));
			} else {
				built.add(new BiosAttributeControl(BiosAttributeName.of(control.attributeName()), control.complex()));
			}
		}
		return List.copyOf(built);
	}
}
