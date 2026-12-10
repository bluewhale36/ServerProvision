/*
 * BIOS 세팅 템플릿 작성/수정 편집기 클라이언트 로직 (vanilla JS, 구 bios-setup.js 이관).
 * - 탭/브레드크럼 네비게이션 (서버가 모든 페이지를 렌더, 클라가 표시 토글)
 * - 도움말 패널 (focus/hover)
 * - 의존성 엔진 (동적 Hidden/GrayOut — 실제 BIOS 처럼 종속 항목을 가림)
 * - 변경분 diff (기준선 data-default 에서 바뀐 (AttributeName→값) 만 전송)
 * - 선택 칸 채우기: data-stored(수정은 저장한 값, 복제는 원본에서 옮긴 값)를 선택값으로만 적용한다. 기준선은 그대로다 (applyStoredValues 참고)
 * - 템플릿 저장: data-save-method/data-save-url (생성 POST · 수정 PUT) → 성공 시 data-done-url 이동
 *   (생성 201 → 목록, 수정 200 → 상세) · 실패 → FormError 배너 + fieldErrors 메타/위젯 매핑
 * - 호환 펌웨어(수정 화면): 값이나 호환 목록이 바뀔 때마다 서버에 판정을 묻고 응답으로 표를 그린다.
 *   판정 규칙은 서버 한 곳에 있고 이 스크립트는 그리기만 한다. 저장할 때 값과 호환 목록을 함께 보낸다.
 * - 저장 사전 차단: name 비어있음 / 변경분 0건 / 호환 펌웨어와 맞지 않는 값(서버가 준 사유) — disabled + tooltip
 */
(function () {
	'use strict';

	const form = document.getElementById('biosForm');
	if (!form) return;
	const saveUrl = form.dataset.saveUrl;
	const saveMethod = (form.dataset.saveMethod || 'POST').toUpperCase();
	const doneUrl = form.dataset.doneUrl;
	// data-base-bios-id = 작성 화면이 고른 기준 펌웨어. 작성 계약은 숫자 타입이므로 여기서 변환한다. 수정 화면에는 없다.
	const baseBiosId = form.dataset.baseBiosId ? Number(form.dataset.baseBiosId) : null;
	const items = document.getElementById('biosItems');
	const tabs = Array.from(document.querySelectorAll('.bios-tab'));
	const pages = Array.from(document.querySelectorAll('.bios-page'));
	const breadcrumb = document.getElementById('biosBreadcrumb');
	const helpText = document.getElementById('biosHelpText');
	const helpMeta = document.getElementById('biosHelpMeta');
	const nameInput = document.getElementById('templateName');
	const descriptionInput = document.getElementById('templateDescription');
	const saveButton = document.getElementById('biosSave');
	const saveWrap = document.getElementById('biosSaveWrap');

	const pageById = new Map();
	pages.forEach(p => pageById.set(p.dataset.page, p));

	let crumbs = []; // [{pageId, title}]

	/* ───────── 네비게이션 ───────── */
	function showPage(pageId) {
		pages.forEach(p => p.classList.toggle('is-active', p.dataset.page === pageId));
		if (items) items.scrollTop = 0;
	}

	function pageTitle(pageId) {
		const p = pageById.get(pageId);
		const t = p && p.querySelector('.bios-page-title');
		return t ? t.textContent : pageId;
	}

	function renderBreadcrumb() {
		breadcrumb.innerHTML = '';
		crumbs.forEach((c, i) => {
			if (i > 0) {
				const sep = document.createElement('span');
				sep.className = 'bios-crumb-sep';
				sep.textContent = '›';
				breadcrumb.appendChild(sep);
			}
			const last = i === crumbs.length - 1;
			const node = document.createElement(last ? 'span' : 'button');
			node.className = 'bios-crumb' + (last ? ' is-current' : '');
			node.textContent = c.title;
			if (!last) {
				node.type = 'button';
				node.addEventListener('click', () => {
					crumbs = crumbs.slice(0, i + 1);
					showPage(c.pageId);
					renderBreadcrumb();
				});
			}
			breadcrumb.appendChild(node);
		});
	}

	function activateTab(pageId) {
		tabs.forEach(t => t.classList.toggle('is-active', t.dataset.menu === pageId));
		crumbs = [{ pageId: pageId, title: pageTitle(pageId) }];
		showPage(pageId);
		renderBreadcrumb();
	}

	function drillInto(pageId) {
		crumbs.push({ pageId: pageId, title: pageTitle(pageId) });
		showPage(pageId);
		renderBreadcrumb();
	}

	function back() {
		if (crumbs.length > 1) {
			crumbs.pop();
			const c = crumbs[crumbs.length - 1];
			showPage(c.pageId);
			renderBreadcrumb();
		}
	}

	tabs.forEach(t => t.addEventListener('click', () => activateTab(t.dataset.menu)));

	items.addEventListener('click', e => {
		const row = e.target.closest('.bios-row--submenu');
		if (!row || !row.dataset.goto) return;
		drillInto(row.dataset.goto);
	});

	/* ───────── 도움말 패널 ───────── */
	function showHelp(row) {
		if (!row) return;
		helpText.textContent = row.dataset.help || '';
		const meta = [];
		const input = row.querySelector('[data-type]');
		if (input && input.dataset.type === 'number') {
			meta.push('범위 ' + input.min + '~' + input.max + ' (증분 ' + input.step + ')');
		}
		if (row.dataset.reset === 'true') meta.push('변경 시 재부팅 필요');
		helpMeta.textContent = meta.join(', ');
	}

	items.addEventListener('focusin', e => showHelp(e.target.closest('.bios-row')));
	items.addEventListener('mouseover', e => {
		const r = e.target.closest('.bios-row');
		if (r) showHelp(r);
	});

	/* ───────── 의존성 엔진 (동적 Hidden/GrayOut) ───────── */
	/* 규칙 하나는 대상, 동작, 항의 목록, 항을 잇는 방식(OR, AND)이다. 서버가 항마다 한 줄씩 싣고 data-rule 로 묶는다. */
	const ruleByIndex = new Map();
	document.querySelectorAll('#biosDepData .bios-dep').forEach(el => {
		const key = el.dataset.rule;
		if (!ruleByIndex.has(key)) {
			ruleByIndex.set(key, { to: el.dataset.to, prop: el.dataset.prop, op: el.dataset.op, terms: [] });
		}
		ruleByIndex.get(key).terms.push({ from: el.dataset.from, cond: el.dataset.cond, fromVal: el.dataset.fromval });
	});
	const rules = Array.from(ruleByIndex.values());
	const ruleSources = new Set();
	rules.forEach(r => r.terms.forEach(t => ruleSources.add(t.from)));
	const targets = new Set(rules.map(r => r.to));

	function cssEsc(s) {
		return (window.CSS && CSS.escape) ? CSS.escape(s) : String(s).replace(/"/g, '\\"');
	}
	function controlOf(attr) { return document.querySelector('[data-attr="' + cssEsc(attr) + '"]'); }
	function rowOf(attr) { return document.querySelector('.bios-row[data-row="' + cssEsc(attr) + '"]'); }

	// MapFromValue 혼합타입(bool false / int 1 / string "Disabled") 정규화 — 타입 엄격 비교 대신 on/off.
	function onOff(v) {
		const s = String(v == null ? '' : v).trim().toLowerCase();
		if (['false', '0', 'disable', 'disabled', 'off', 'no'].indexOf(s) >= 0) return 'off';
		if (['true', '1', 'enable', 'enabled', 'on', 'yes'].indexOf(s) >= 0) return 'on';
		return s;
	}

	/* 조절 설정은 대상과 같은 화면의 위젯을 먼저 읽는다. 같은 설정이 여러 화면에 놓인 자료에서 화면마다 따로 움직이게 한다. */
	function sourceFor(attr, page) {
		const selector = '[data-attr="' + cssEsc(attr) + '"]';
		return (page && page.querySelector(selector)) || document.querySelector(selector);
	}

	/* 항 하나. 조절 설정이 화면에 없으면 평가하지 않는다(null). */
	function termHolds(term, page) {
		const src = sourceFor(term.from, page);
		if (!src) return null;
		const same = onOff(src.value) === onOff(term.fromVal);
		return term.cond === 'NEQ' ? !same : same;
	}

	function ruleApplies(rule, page) {
		const results = rule.terms.map(t => termHolds(t, page)).filter(r => r !== null);
		if (!results.length) return false;
		if (rule.op === 'AND') return results.length === rule.terms.length && results.every(Boolean);
		return results.some(Boolean);
	}

	/* 대상 설정의 위젯이 여러 화면에 있으면 모두에 적용한다. */
	function evalTarget(attr) {
		const governing = rules.filter(r => r.to === attr);
		if (!governing.length) return;
		document.querySelectorAll('[data-attr="' + cssEsc(attr) + '"]').forEach(ctrl => {
			const page = ctrl.closest('.bios-page');
			let hidden = false, gray = false;
			governing.forEach(r => {
				if (!ruleApplies(r, page)) return;
				if (r.prop === 'HIDDEN') hidden = true;
				else if (r.prop === 'GRAYOUT') gray = true;
			});
			const row = ctrl.closest('.bios-row');
			if (row) {
				row.classList.toggle('is-hidden', hidden);
				row.classList.toggle('is-grayout', gray && !hidden);
			}
			ctrl.disabled = ctrl.dataset.readonly === 'true' || hidden || gray;
		});
	}

	function evalAll() { targets.forEach(evalTarget); }

	// 조건부 활성 orphan (XML 에 없는 종속 속성): 같은 페이지의 controller 값에 따라 활성/강제.
	// controller 를 같은 페이지(.bios-page) 범위에서 찾아 전역 중복 data-attr 와의 잘못된 결합을 피한다.
	function applyConditionals() {
		document.querySelectorAll('[data-enable-when]').forEach(ctrl => {
			const page = ctrl.closest('.bios-page');
			const controller = page ? page.querySelector('[data-attr="' + cssEsc(ctrl.dataset.enableWhen) + '"]') : null;
			const enabled = !!controller && controller.value === ctrl.dataset.enableValue;
			const row = ctrl.closest('.bios-row');
			if (enabled) {
				ctrl.disabled = ctrl.dataset.readonly === 'true';
				if (row) row.classList.remove('is-grayout');
			} else {
				if (ctrl.dataset.forced != null && ctrl.dataset.forced !== '') {
					ctrl.value = ctrl.dataset.forced; // controller 가 enable 값이 아니면 특정 값으로 강제.
				}
				ctrl.disabled = true;
				if (row) row.classList.add('is-grayout');
			}
		});
	}

	items.addEventListener('change', e => {
		const attr = e.target.dataset && e.target.dataset.attr;
		// 전이적 의존성 체인(A→B→C)까지 한 번에 반영하려면 직접 target 만 보지 말고 전체 closure 를 재평가한다.
		// (직접 target 만 보면, 중간 노드가 disabled 되어 change 이벤트를 못 내보내 체인이 stale 해진다.)
		if (attr && ruleSources.has(attr)) {
			evalAll();
		}
		applyConditionals(); // controller 변경 시 조건부 orphan 활성/강제 갱신 (dep source 가 아닐 수 있어 항상 호출).
		updateSaveGate();    // 값 변경 = diff 변동 → 저장 차단 판정 갱신.
		requestCompatibility();
	});

	/* ───────── 변경분 diff ───────── */
	/* E3-3 CP5 F-1 — 같은 속성이 여러 페이지에 위젯으로 놓이는 경우(SetupData 의 중복 배치, 23 속성)를 다룬다.
	   ① 빈 값(저장값이 새 레지스트리 선택지에 없어 비어 보이는 select)은 "선택 안 함" 이지 값이 아니므로 싣지 않는다.
	   ② 중복 위젯 중 사용자가 만진 것(data-stored 와 다른 값)이 다른 페이지의 안 만진 것보다 우선한다 —
	      뒤에 오는 위젯이 앞의 선택을 덮어쓰지 않는다. */
	function collectChanged() {
		const picked = {};
		document.querySelectorAll('[data-attr]').forEach(ctrl => {
			if (ctrl.disabled) return; // readonly / hidden / grayout 제외
			const row = ctrl.closest('.bios-row');
			if (row && (row.classList.contains('is-hidden') || row.classList.contains('is-grayout'))) return;
			const cur = String(ctrl.value);
			if (cur === '') return;
			const def = ctrl.dataset.default != null ? String(ctrl.dataset.default) : '';
			const stored = ctrl.dataset.stored != null ? String(ctrl.dataset.stored) : null;
			// "만진 위젯" 의 기준 — 수정 모드는 저장값, 생성 모드는 기본값이다. 생성 모드에서 stored 가 없다고 전부
			// touched 로 보면 중복 배치 속성(TCG003 이 두 페이지에 있는 경우)의 뒤 위젯(기본값 그대로)이 앞의 변경을
			// 덮어 저장 게이트가 "변경 없음" 으로 남았다(S17-3 CP5 관찰 · HF14).
			const touched = stored == null ? cur !== def : cur !== stored;
			const prev = picked[ctrl.dataset.attr];
			if (prev && prev.touched && !touched) return;
			picked[ctrl.dataset.attr] = { cur, touched, def };
		});
		const changed = {};
		Object.keys(picked).forEach(attr => {
			if (picked[attr].cur !== picked[attr].def) changed[attr] = picked[attr].cur;
		});
		return changed;
	}

	/* ───────── 저장 사전 차단 (서버 판정과 동일 SSOT) ─────────
	   서버: name @NotBlank(400) / 유효 변경분 0건 emptyDiff(400).
	   UI 는 같은 조건을 disabled + tooltip 으로 선차단하고, 서버 검증은 direct POST 안전망으로 남는다. */
	function saveBlockReasons() {
		const reasons = [];
		if (!nameInput || !nameInput.value.trim()) reasons.push('템플릿 명칭을 입력해야 합니다.');
		if (Object.keys(collectChanged()).length === 0) reasons.push('기본값에서 변경된 속성이 없습니다.');
		return reasons.concat(compatibilityBlockReasons());
	}

	function updateSaveGate() {
		const reasons = saveBlockReasons();
		const blocked = reasons.length > 0;
		if (saveButton) saveButton.disabled = blocked;
		if (saveWrap) {
			saveWrap.dataset.tooltip = reasons.join(' ');
			saveWrap.dataset.tooltipActive = String(blocked);
		}
	}

	if (nameInput) nameInput.addEventListener('input', updateSaveGate);
	// number 입력 타이핑은 change 전에 diff 가 변한다. 호환 판정도 그 값으로 다시 묻는다.
	items.addEventListener('input', () => { updateSaveGate(); requestCompatibility(); });

	/* ───────── 호환 펌웨어 (수정 화면) ─────────
	   표의 행, 판정, 차이, [추가] 와 [저장] 의 비활성 사유는 모두 판정 미리 보기 응답이 정한다.
	   행의 마크업과 글자는 편집 화면의 template 요소에 있고 여기서는 복제해 값만 넣는다. */
	const compat = document.getElementById('biosCompat');
	const compatRows = compat ? compat.querySelector('[data-compat-rows]') : null;
	const compatError = compat ? compat.querySelector('[data-compat-error]') : null;
	let compatibleIds = compat ? (compat.dataset.initialIds || '').split(',').filter(Boolean).map(Number) : [];
	/* 화면을 열 때의 템플릿 버전. 저장에 실어, 그 사이 템플릿이 바뀌었으면 서버가 거절하게 한다. */
	const templateVersion = compat && compat.dataset.templateVersion ? Number(compat.dataset.templateVersion) : null;
	let compatSaveBlocks = [];  // 서버가 준 저장 차단 사유
	let compatPending = false;  // 판정 응답을 기다리는 중에는 저장을 막는다
	let compatSequence = 0;     // 늦게 도착한 응답은 버린다
	let compatTimer = null;

	function compatibilityBlockReasons() {
		if (!compat) return [];
		return compatPending ? [compat.dataset.pendingReason] : compatSaveBlocks;
	}

	function requestCompatibility() {
		if (!compat) return;
		compatPending = true;
		updateSaveGate();
		clearTimeout(compatTimer);
		compatTimer = setTimeout(fetchCompatibility, 250);
	}

	async function fetchCompatibility() {
		const sequence = ++compatSequence;
		let body = null;
		try {
			const res = await fetch(compat.dataset.previewUrl, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
				body: JSON.stringify({ attributes: collectChanged(), compatibleBiosIds: compatibleIds })
			});
			if (res.ok) body = await res.json();
		} catch (err) {
			body = null;
		}
		if (sequence !== compatSequence) return;
		// 판정하지 못하면 저장을 막지 않는다. 서버가 저장할 때 같은 규칙으로 다시 판정한다.
		compatSaveBlocks = body ? (body.saveBlockReasons || []) : [];
		compatError.hidden = !!body;
		if (body) renderCompatibility(body.firmwares || []);
		compatPending = false;
		updateSaveGate();
	}

	function cloneTemplate(id) {
		return document.getElementById(id).content.firstElementChild.cloneNode(true);
	}

	function renderCompatibility(firmwares) {
		// 펼쳐 둔 차이 목록은 다시 그린 뒤에도 펼쳐 둔다.
		const opened = Array.from(compatRows.querySelectorAll('details[open]'))
			.map(details => details.closest('tr').dataset.biosId);
		const rows = firmwares.length ? firmwares.map(compatibilityRow) : [cloneTemplate('biosCompatEmptyTemplate')];
		compatRows.replaceChildren(...rows);
		opened.forEach(id => {
			const details = compatRows.querySelector('tr[data-bios-id="' + id + '"] details');
			if (details) details.open = true;
		});
	}

	function compatibilityRow(row) {
		const tr = cloneTemplate('biosCompatRowTemplate');
		tr.dataset.biosId = row.firmware.biosId;
		// 해당하지 않는 조각은 지운다. 남긴 조각을 돌려준다.
		const part = (name, shown) => {
			const el = tr.querySelector('[data-compat="' + name + '"]');
			if (shown === false) { el.remove(); return null; }
			return el;
		};
		const version = part('version');
		version.textContent = row.firmware.version;
		part('listed', row.listed);
		(row.firmware.badges || []).forEach(badge => {
			const el = cloneTemplate('biosCompatBadgeTemplate');
			el.classList.add(badge.cssClass);
			el.textContent = badge.label;
			version.parentElement.append(' ', el);
		});

		part('unjudged', !row.judged);
		part('matched', row.judged && row.mismatches.length === 0);
		if (part('mismatched', row.judged && row.mismatches.length > 0)) {
			part('mismatches').replaceChildren(...row.mismatches.map(mismatchItem));
		}

		part('no-differences-unjudged', !row.judged);
		part('no-differences', row.judged && row.differences.length === 0);
		if (part('differences', row.judged && row.differences.length > 0)) {
			part('difference-count').textContent = row.differences.length;
			part('difference-items').replaceChildren(...row.differences.map(differenceItem));
			part('firmware-only-note', row.firmwareOnlyItems);
		}

		const remove = part('remove', row.listed);
		const add = part('add', !row.listed && !row.addBlockReason);
		const blocked = part('add-blocked', !row.listed && !!row.addBlockReason);
		if (remove) remove.addEventListener('click', () => changeCompatible(row.firmware.biosId, false));
		if (add) add.addEventListener('click', () => changeCompatible(row.firmware.biosId, true));
		if (blocked) blocked.dataset.tooltip = row.addBlockReason;
		return tr;
	}

	function mismatchItem(mismatch) {
		const li = cloneTemplate('biosCompatMismatchTemplate');
		li.querySelector('[data-item="name"]').textContent = mismatch.displayName;
		li.querySelector('[data-item="attribute"]').textContent = mismatch.attributeName;
		li.querySelector('[data-item="detail"]').textContent = mismatch.detail;
		return li;
	}

	function differenceItem(difference) {
		const li = cloneTemplate('biosCompatDifferenceTemplate');
		li.querySelector('[data-item="kind"]').textContent = difference.kindLabel;
		li.querySelector('[data-item="name"]').textContent = difference.displayName;
		li.querySelector('[data-item="attribute"]').textContent = difference.attributeName;
		// 있고 없음만 보는 종류는 견줄 값이 없다.
		if (difference.baseValue == null || difference.firmwareValue == null) {
			li.querySelector('[data-item="values"]').remove();
		} else {
			li.querySelector('[data-item="base"]').textContent = difference.baseValue;
			li.querySelector('[data-item="firmware"]').textContent = difference.firmwareValue;
		}
		return li;
	}

	function changeCompatible(biosId, listed) {
		compatibleIds = compatibleIds.filter(id => id !== biosId);
		if (listed) compatibleIds.push(biosId);
		requestCompatibility();
	}

	/* ───────── 템플릿 저장 (XHR — 생성 POST / 수정 PUT) ───────── */
	form.addEventListener('submit', async e => {
		e.preventDefault();
		if (saveButton && saveButton.disabled) return; // F4/requestSubmit 우회 대비 게이트 재확인.
		clearErrors();
		const payload = {
			name: nameInput ? nameInput.value.trim() : '',
			description: descriptionInput && descriptionInput.value.trim() !== '' ? descriptionInput.value.trim() : null,
			attributes: collectChanged()
		};
		if (saveMethod === 'POST') {
			payload.baseBiosId = baseBiosId; // 작성 계약에만 있다. 기준 펌웨어는 작성 뒤 바뀌지 않는다.
		} else {
			payload.compatibleBiosIds = compatibleIds; // 수정은 값과 호환 펌웨어 목록을 한 번에 보낸다.
			payload.version = templateVersion; // 화면을 연 뒤 템플릿이 바뀌었으면 서버가 409 로 거절한다.
		}
		if (saveButton) saveButton.disabled = true; // 이중 제출 방지.
		try {
			const res = await fetch(saveUrl, {
				method: saveMethod,
				headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
				body: JSON.stringify(payload)
			});
			if (res.ok) {
				window.location.href = doneUrl; // 생성 201 → 목록 / 수정 200 → 상세.
				return;
			}
			const body = await res.json().catch(() => null);
			renderError(body || { message: '요청을 처리하지 못했습니다. 다시 시도해야 합니다.' });
		} catch (err) {
			renderError({ message: '서버와 통신할 수 없습니다.' });
		} finally {
			updateSaveGate(); // 실패 시 게이트 재산정으로 버튼 복원 (성공 시엔 페이지 이탈).
		}
	});

	/* ───────── 서버 에러 매핑 ─────────
	   ApiErrorResponse {message, fieldErrors:[{field,message}], code} 를
	   ① AttributeName 형 필드(위젯 존재) → 해당 행 has-error + 페이지 자동 전환/스크롤,
	     메시지는 displayName 라벨로 배너에 병기 (위젯 행에는 텍스트 슬롯이 없음).
	   ② 그 외(name/description/attributes 등) → FormError(공통 헬퍼)가 메타 필드/배너에 매핑. */
	function renderError(body) {
		const fieldErrors = (body && body.fieldErrors) || [];
		const metaErrors = [];
		const widgetErrors = [];
		fieldErrors.forEach(fe => {
			if (fe && fe.field && controlOf(fe.field)) widgetErrors.push(fe);
			else metaErrors.push(fe);
		});

		widgetErrors.forEach(fe => {
			const ctrl = controlOf(fe.field);
			const row = ctrl && ctrl.closest('.bios-row');
			if (row) row.classList.add('has-error');
		});
		if (widgetErrors.length) revealAttribute(widgetErrors[0].field);

		if (window.FormError) {
			// field 없는 항목은 FormError 가 배너로 폴백한다 — 위젯 에러를 displayName 라벨로 변환해 동봉.
			const bannerFallbacks = widgetErrors.map(fe => ({ message: widgetLabel(fe.field) + ': ' + (fe.message || '') }));
			window.FormError.renderResponse({
				message: body && body.message,
				fieldErrors: metaErrors.concat(bannerFallbacks)
			});
		}
	}

	// 위젯 행 라벨은 DisplayName(사용자 표시명) — AttributeName(원시 키)은 위젯을 못 찾을 때의 보조 폴백.
	function widgetLabel(attr) {
		const row = rowOf(attr);
		const label = row && row.querySelector('.bios-label');
		return label ? label.textContent : attr;
	}

	// 에러 위젯이 있는 페이지로 자동 전환: data-parent 체인을 따라 탭→하위 페이지 순서로 재현 후 스크롤.
	function revealAttribute(attr) {
		const row = rowOf(attr);
		const page = row && row.closest('.bios-page');
		if (!page) return;
		const chain = [];
		let node = page, guard = 0;
		while (node && guard++ < 20) {
			chain.unshift(node);
			node = pageById.get(node.dataset.parent);
		}
		activateTab(chain[0].dataset.page);
		for (let i = 1; i < chain.length; i++) drillInto(chain[i].dataset.page);
		row.scrollIntoView({ block: 'center' });
	}

	function clearErrors() {
		document.querySelectorAll('.bios-row.has-error').forEach(r => r.classList.remove('has-error'));
		if (window.FormError) window.FormError.clear();
	}

	/* ───────── 기본값 복원 (F3) ───────── */
	function resetDefaults() {
		document.querySelectorAll('[data-attr]').forEach(ctrl => {
			ctrl.value = ctrl.dataset.default != null ? ctrl.dataset.default : '';
		});
		clearErrors();
		evalAll();
		applyConditionals();
		updateSaveGate();
		requestCompatibility();
	}
	document.getElementById('biosResetDefaults').addEventListener('click', resetDefaults);

	/* ───────── 키보드 단축키 ───────── */
	document.addEventListener('keydown', e => {
		if (e.key === 'Escape') {
			back();
		} else if (e.key === 'F4') {
			e.preventDefault();
			form.requestSubmit();
		} else if (e.key === 'F3') {
			e.preventDefault();
			resetDefaults();
		}
	});

	/* ───────── 선택 칸 채우기 (수정은 저장한 값, 복제는 원본에서 옮긴 값) ─────────
	   data-stored 는 위젯의 "선택값"만 저장값으로 세팅하고 data-default(diff 기준선)는 생성 때와
	   동일하게 둔다 → collectChanged() 가 기준선 대비 "전체 변경분"을 재수집해 PUT 의 전체 교체
	   의미론을 충족하고, 사용자가 기본값으로 되돌린 속성은 diff 에서 자연 탈락한다(별도 삭제 연산 불필요).
	   저장값이 카탈로그 개정으로 옵션에서 사라진 경우 select 는 값 세팅이 무시되어 기본값에 머문다
	   (stale 속성 재저장 시 탈락 — 상세 페이지가 경고로 안내). */
	function applyStoredValues() {
		document.querySelectorAll('[data-attr]').forEach(ctrl => {
			const stored = ctrl.dataset.stored;
			if (stored == null) return; // 생성 화면·미저장 속성 — 서버가 data-stored 를 렌더하지 않는다.
			ctrl.value = stored;
		});
	}

	/* ───────── 초기화 ───────── */
	applyStoredValues();
	if (tabs.length) activateTab(tabs[0].dataset.menu);
	// storedValue 적용 직후 1회 재평가 — 저장값이 controller 인 의존성/조건부 orphan 도 라이브 상태로 정렬.
	evalAll();
	applyConditionals();
	updateSaveGate();
	requestCompatibility();
})();
