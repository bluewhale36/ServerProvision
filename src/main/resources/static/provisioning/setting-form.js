/**
 * 세팅 정의서 작성/수정 폼 공유 로직 (setting-new.html / setting-edit.html 공용).
 *
 * 레거시 setting-form.js 를 renew 계약에 맞춰 정리 이식한 것 :
 *  - 판별자 정정         : BASIC_UPDATES → BASIC_UPDATE
 *  - 엔드포인트 변경     : /pxe/v1/setting/api/* → /provisioning/setting (form data-* 로 주입)
 *  - /api/validate 사전검증 흐름 제거 — 제출 시 바로 POST/PUT (U2-3 에서 재도입 예정)
 *  - alert() 미사용      : 폼 배너(.n-form-banner) + 인라인 필드 에러 + window.ErrorModal
 *  - 동적 행은 <template> 복제 — 서버 enum 선택지는 Thymeleaf 가 렌더, JS 는 값만 채운다
 *  - deprecated 자원 선택 : 확인 modal(ConfirmModal 'deprecatedUse') + 라벨 옆 '지원 중단' 뱃지.
 *    저장은 막지 않는다. pre-fill 경로는 뱃지만 갱신하고 modal 을 띄우지 않는다.
 *
 * 전송 JSON 계약 (dto/request 의 @JsonProperty 와 일치해야 한다) :
 *   {name, processList:[{type, ...}]}
 *   type: BASIC_UPDATE | BASIC_SETTING | OS_INSTALLATION | OS_SETTING
 *   OS 항목의 2단 판별자 osFamily: RHEL_BASED | DEBIAN_BASED | WINDOWS (E4-1-a-2)
 *   BASIC_UPDATE selector : boardModel {mode: SPECIFIED, boardModelIds: [id...]} (1 개 이상, U10)
 *                           + bios/bmc {mode: LATEST|SPECIFIED, firmwareId}
 *                           (SSOT: 보드가 하나일 때만 BIOS/BMC 지정 — UI 가 고정+disabled 로 1차 차단)
 *   BASIC_SETTING : boardModel 은 펌웨어 업데이트 단계와 같다. biosSettingTemplateIds [id...] (U10 Q5 :
 *                   고른 보드의 템플릿만, 보드마다 1 개 이상, 같은 보드 템플릿끼리 선언 펌웨어 겹침 불가)
 *   boolean 키 : isUTC / isGrow / isKDumpEnabled / isSudoer / isPasswordEncrypted / keepExistingPassword
 */
(function () {
    'use strict';

    document.addEventListener('DOMContentLoaded', function () {
        const form = document.getElementById('settingForm');
        if (!form) return;

        const banner = form.querySelector('.n-form-banner');
        const showBanner = lines => UiUtil.showBanner(banner, lines);
        /** 스크립트가 칸의 값을 바꿨을 때 내는 사건의 이름(HF60). 제출 오류를 지우는 쪽이 듣는다. */
        const FIELD_EDITED = 'field:edited';
        /** 칸 안에 있지만 값이 아닌 입력(목록을 좁히는 검색칸). 여기 치는 글자로는 제출 오류를 지우지 않는다. */
        const SEARCH_BOXES = '[data-board-q], [data-picker-q], .n-lookup-search input';

        /* ─────────────────────────── 공통 유틸 ─────────────────────────── */

        function selectedOption(select) {
            return select && select.selectedIndex >= 0 ? select.options[select.selectedIndex] : null;
        }

        function intOrNull(value) {
            const n = parseInt(value, 10);
            return Number.isNaN(n) ? null : n;
        }

        function splitCsv(value) {
            return String(value || '').split(',').map(v => v.trim()).filter(v => v.length > 0);
        }

        /**
         * 직렬화 키 방어 판독 — initialSettingJson 은 backend 가 Lombok getter 기준으로 직렬화하므로
         * is-접두 boolean 필드의 출력 키가 요청 계약 키(isUTC 등)와 다를 수 있다
         * (예: isUTC() getter → "utc"/"UTC" 로 mangling 될 가능성). 후보 키를 순서대로 조회한다.
         */
        function pickBool(obj) {
            if (!obj) return false;
            for (let i = 1; i < arguments.length; i++) {
                const key = arguments[i];
                if (typeof obj[key] !== 'undefined' && obj[key] !== null) return !!obj[key];
            }
            return false;
        }

        function cloneTemplateRow(templateId) {
            const tpl = document.getElementById(templateId);
            return tpl ? tpl.content.firstElementChild.cloneNode(true) : null;
        }

        function bindRowRemove(row) {
            const btn = row.querySelector('[data-row-remove]');
            if (btn) btn.addEventListener('click', () => row.remove());
        }

        /* ─────────────────────────── 단계 카드 추가/제거 ─────────────────────────── */

        const emptyNotice = document.getElementById('stepEmptyNotice');

        function cardOf(type) {
            return form.querySelector('[data-process-card="' + UiUtil.cssEscape(type) + '"]');
        }

        function activeCards() {
            return Array.from(form.querySelectorAll('[data-process-card]:not([hidden])'));
        }

        function addButtonOf(type) {
            return form.querySelector('[data-step-add="' + UiUtil.cssEscape(type) + '"]');
        }

        function refreshEmptyNotice() {
            if (emptyNotice) emptyNotice.hidden = activeCards().length > 0;
        }

        /* HF34 — 단계 사이 선행 관계는 서버 enum(SettingProcessType.requiredStep)이 추가 버튼의 data-step-requires 로 내려 준다.
           JS 는 단계 이름을 분기하지 않고, 사유 문구도 폼의 data-step-remove-blocked(MessageSource)를 받아 {0} 만 채운다. */
        const removeBlockedMessage = form.dataset.stepRemoveBlocked || '';

        function requiredStepOf(type) {
            const btn = addButtonOf(type);
            return btn ? (btn.dataset.stepRequires || null) : null;
        }

        function stepNameOf(type) {
            const btn = addButtonOf(type);
            return btn ? btn.dataset.stepName : type;
        }

        /** 사용자가 고른 단계를 연다. 선행 단계의 선행까지 끝까지 따라가 앞 단계부터 연다(E4-1-b-7 D-12: OS 설정 → OS 설치 → RAID 구성).
            저장본 pre-fill 은 addStep 을 직접 불러 저장본을 바꾸지 않는다. */
        function addStepWithRequired(type) {
            const required = requiredStepOf(type);
            if (required) addStepWithRequired(required);
            if (type === requiredStepOf('BASIC_SETTING')) adoptBsBoardIntoFirmwareStep();
            addStep(type);
        }

        /** 열린 단계가 선행으로 둔 단계는 [단계 제거] 를 잠그고 같은 차단 사유를 곁 글자와 tooltip 에 보인다(서버 가드는 HF32). */
        function syncRemoveLocks() {
            const openTypes = activeCards().map(card => card.dataset.processCard);
            form.querySelectorAll('[data-process-card]').forEach(card => {
                const wrap = card.querySelector('[data-step-remove-wrap]');
                const btn = wrap ? wrap.querySelector('[data-step-remove]') : null;
                if (!btn) return;
                const dependent = openTypes.find(type => requiredStepOf(type) === card.dataset.processCard);
                const reason = dependent ? removeBlockedMessage.split('{0}').join(stepNameOf(dependent)) : '';
                btn.disabled = !!dependent;
                wrap.setAttribute('data-tooltip-active', dependent ? 'true' : 'false');
                if (dependent) wrap.setAttribute('data-tooltip', reason);
                else wrap.removeAttribute('data-tooltip');
                const reasonText = card.querySelector('[data-step-remove-reason]');
                if (reasonText) {
                    reasonText.textContent = reason;
                    reasonText.hidden = !dependent;
                }
            });
        }

        function addStep(type) {
            const card = cardOf(type);
            if (!card || !card.hidden) return;
            card.hidden = false;
            card.open = true;
            const btn = addButtonOf(type);
            if (btn) btn.disabled = true;
            refreshEmptyNotice();
            syncRemoveLocks();
            syncOsSelectionLock();
            syncBsBoardLock();
            refreshBsTemplateRules(); // BASIC_UPDATE/BASIC_SETTING 카드 유무가 템플릿 선택 규칙에 반영된다
            // U4-1-2 — RAID 구성 카드를 처음 열면 우선순위 기본 행을 채운다(E26 — 정의서는 언제나 값을 갖고 기본값은 폼이 채운 값).
            // 수정 pre-fill 은 이 뒤에 저장본으로 덮어쓴다. OS 설치 카드의 유무가 OS 후보 안내에 걸리므로 진리표도 다시 본다.
            if (type === 'RAID_CONFIGURATION' && rcPriorityTbody && !priorityRows().length) resetPriorityRows();
            applyDiskGroupConstraints();
        }

        function removeStep(type) {
            const card = cardOf(type);
            if (!card || card.hidden) return;
            card.hidden = true;
            const btn = addButtonOf(type);
            if (btn) btn.disabled = false;
            refreshEmptyNotice();
            syncRemoveLocks();
            syncOsSelectionLock();
            syncBsBoardLock();
            refreshBsTemplateRules(); // 펌웨어 단계 제거 ⇒ AUTO 취급으로 재평가
            applyDiskGroupConstraints(); // OS 설치 카드 제거 ⇒ OS 후보 안내 재평가(U4-1-2)
        }

        form.querySelectorAll('[data-step-add]').forEach(btn => {
            btn.addEventListener('click', () => addStepWithRequired(btn.dataset.stepAdd));
        });

        form.querySelectorAll('[data-step-remove]').forEach(btn => {
            btn.addEventListener('click', e => {
                // summary 내부 버튼 — preventDefault 로 details 토글을 막는다.
                e.preventDefault();
                e.stopPropagation();
                const card = btn.closest('[data-process-card]');
                if (card) removeStep(card.dataset.processCard);
            });
        });

        refreshEmptyNotice();

        /* ─────────────────────────── BASIC_UPDATE : 메인보드 여럿 · 펌웨어 선택(U10) ─────────────────────────── */

        // 센티널 option 값 = mode enum 상수명 (FirmwareSelectionMode.LATEST).
        const FIRMWARE_LATEST = 'LATEST';

        const buBoardPanel = document.getElementById('buBoardPanel');
        const buBios = document.getElementById('buBios');
        const buBmc = document.getElementById('buBmc');

        function boardChecks() {
            return buBoardPanel ? Array.from(buBoardPanel.querySelectorAll('input[type="checkbox"]')) : [];
        }

        /** 펌웨어 업데이트 단계에서 고른 메인보드 id(문자열). */
        function chosenBoardIds() {
            return boardChecks().filter(chk => chk.checked).map(chk => chk.value);
        }

        /** 보드가 하나로 정해졌으면 그 id, 아니면 null. 그때만 버전을 지정할 수 있다(BasicUpdateRequest.isFirmwareSelectionCoherent). */
        function singleBoardId() {
            const ids = chosenBoardIds();
            return ids.length === 1 ? ids[0] : null;
        }

        function boardNameOf(id) {
            const chk = boardChecks().find(candidate => candidate.value === id);
            return chk ? chk.dataset.boardName : id;
        }

        /** 보드를 하나도 고르지 않았으면 그 사실을 칸 아래에 보인다. 저장은 제출 전 검사가 막는다. */
        function refreshBoardRequiredHint() {
            const hint = document.getElementById('buBoardRequiredHint');
            if (hint) hint.hidden = !stepOpen('BASIC_UPDATE') || chosenBoardIds().length > 0;
        }

        /**
         * 펌웨어 select 를 보드 선택 상태에 정렬한다 — SSOT 규칙
         * (BasicUpdateRequest.isFirmwareSelectionCoherent)의 UI 1차 차단 구현 :
         *   보드 AUTO      ⇒ '최신 버전' 고정 + disabled (+ wrapper tooltip 활성)
         *   보드 SPECIFIED ⇒ 활성화, '최신 버전' + 해당 보드의 펌웨어(data-board-id)만 선택 가능
         */
        function syncFirmwareSelect(select, autoLocked, boardId) {
            if (!select) return;
            select.querySelectorAll('option[data-board-id]').forEach(opt => {
                const match = !autoLocked && !!boardId && opt.dataset.boardId === boardId;
                opt.classList.toggle('unavailable', !match);
                opt.disabled = !match;
            });
            if (autoLocked) {
                select.value = FIRMWARE_LATEST;
                select.disabled = true;
            } else {
                select.disabled = false;
                // 다른 보드의 펌웨어가 남아 있으면 '최신 버전' 으로 초기화
                const current = selectedOption(select);
                if (!current || current.disabled) select.value = FIRMWARE_LATEST;
            }
            // 잠금 상태에서만 tooltip 노출 (활성 상태의 noise 회피 — S5-3-2 관례)
            const wrap = select.closest('.n-btn-tooltip-wrap');
            if (wrap) wrap.setAttribute('data-tooltip-active', autoLocked ? 'true' : 'false');
            // SPECIFIED 보드에 등록 펌웨어 0개 — 저장은 막지 않는 인지용 경고(실행 시 해당 축 skip, 사용자 확정).
            // BIOS 쪽은 BIOS 설정 단계가 있으면 문장이 달라지므로 refreshBiosEmptyHint 가 맡는다.
            if (select === buBios) {
                refreshBiosEmptyHint();
                return;
            }
            const emptyHint = document.getElementById('buBmcEmptyHint');
            if (emptyHint) {
                const hasAny = !autoLocked && !!boardId
                    && !!select.querySelector('option[data-board-id="' + UiUtil.cssEscape(boardId) + '"]');
                emptyHint.hidden = autoLocked || !boardId || hasAny;
            }
        }

        function stepOpen(type) {
            const card = cardOf(type);
            return !!card && !card.hidden;
        }

        /**
         * 지정한 보드에 승인된 BIOS 펌웨어가 없을 때의 안내. BIOS 설정 단계가 없으면 실행 때 BIOS 업데이트를 생략한다는 문장,
         * 있으면 생략할 수 없어 개시가 막힌다는 문장을 보인다. 둘째 문장은 정의서 상세의 경고와 같은 것을 서버가 내려 준다.
         */
        function refreshBiosEmptyHint() {
            const skipHint = document.getElementById('buBiosEmptyHint');
            const blocksHint = document.getElementById('buBiosEmptyBlocksHint');
            if (!skipHint || !blocksHint || !buBios) return;
            const boardId = singleBoardId();
            const empty = !!boardId
                && !buBios.querySelector('option[data-board-id="' + UiUtil.cssEscape(boardId) + '"]');
            const blocksStart = empty && stepOpen('BASIC_SETTING');
            skipHint.hidden = !empty || blocksStart;
            blocksHint.hidden = !blocksStart;
        }

        /**
         * 그 메인보드에서 이 정의서가 구울 BIOS 펌웨어. '최신 버전' 이면 서버가 표시한 굽기 목표(data-flash-target),
         * 지정이면 고른 펌웨어다. 쓸 펌웨어가 없으면 null.
         */
        function biosTargetOf(boardId) {
            if (!buBios || !boardId) return null;
            const specified = singleBoardId() === boardId && buBios.value !== FIRMWARE_LATEST;
            const option = specified
                ? selectedOption(buBios)
                : buBios.querySelector('option[data-board-id="' + UiUtil.cssEscape(boardId) + '"][data-flash-target="true"]');
            return option ? {id: option.value, version: option.textContent.trim()} : null;
        }

        // 저장된 지정 펌웨어의 id → 버전(수정 화면의 초기값이 싣는다). 선택지에서 사라진 지정의 이름을 안내에 싣는 데만 쓴다.
        let savedFirmwareVersions = {bios: {}, bmc: {}};

        /**
         * 저장된 지정 펌웨어를 더 고를 수 없어 '최신 버전' 으로 바꿔 보였다는 안내(수정 화면).
         * 정의서의 뜻이 말없이 바뀌지 않게 하려는 것이라, 사용자가 이 칸의 값을 직접 고를 때만 내린다
         * (보드를 바꿔도 저장하면 최신 버전이 되는 사실은 그대로다).
         */
        function setStaleFirmwareHint(select, shown, version) {
            const hint = document.getElementById(select === buBios ? 'buBiosStaleHint' : 'buBmcStaleHint');
            if (!hint) return;
            hint.hidden = !shown;
            const name = hint.querySelector('[data-stale-version]');
            if (name) {
                name.textContent = version ? '(' + version + ')' : '';
                name.hidden = !version;
            }
        }

        /* ---- 메인보드 고르기 (Miller 3 열, U11) ----
           칸을 오가고 거르는 일만 한다. 무엇이 골라졌는지는 위의 boardChecks() 계열이 맡는다.
           선언을 onBoardModelChange 의 초기 호출보다 앞에 둔다(그 호출이 요약 줄을 갱신한다). */

        const boardSearch = document.querySelector('[data-board-q]');
        let openBoardVendor = '';
        let boardQuery = '';

        function boardItems() {
            return buBoardPanel ? Array.from(buBoardPanel.querySelectorAll('.n-miller-item-choice')) : [];
        }

        function boardVendorButtons() {
            return buBoardPanel ? Array.from(buBoardPanel.querySelectorAll('.n-miller-item[data-vendor]')) : [];
        }

        function vendorOfBoard(boardId) {
            const item = boardItems().find(candidate => candidate.dataset.boardId === String(boardId));
            const panel = item ? item.closest('.n-miller-version-panel') : null;
            return panel ? panel.dataset.vendor : '';
        }

        /** 스크립트가 체크를 넣을 수 있는 메인보드인가. 막힌 체크박스에 넣은 체크는 사용자가 풀 수 없고 저장이 거절된다. */
        function boardSelectable(chk) {
            return !chk.disabled;
        }

        /**
         * 저장돼 있던 메인보드를 다시 체크한다. 고를 수 있는 것만 체크하고, 체크하지 못한 id(막혔거나 후보에 없음)를 돌려준다.
         * change 이벤트는 내지 않는다. 부르는 쪽이 onBoardModelChange 로 파생 상태를 맞춘다.
         */
        function restoreSavedBoards(savedIds) {
            const saved = savedIds.map(String);
            const restored = [];
            boardChecks().forEach(chk => {
                const wanted = saved.includes(chk.value) && boardSelectable(chk);
                if (wanted) restored.push(chk.value);
                chk.checked = wanted;
            });
            return saved.filter(id => !restored.includes(id));
        }

        // 저장된 메인보드의 id 와 이름(수정 화면의 초기값이 싣는다). 더 고를 수 없게 된 메인보드의 이름을 안내에 싣는 데만 쓴다.
        let savedBoardNames = {};
        let staleBoardIds = [];
        let savedBsTemplateIds = [];   // BIOS 설정 단계에 저장돼 있던 템플릿. 함께 빠지는 템플릿의 이름을 안내에 싣는 데만 쓴다

        function parenthesized(names) {
            return names.length > 0 ? '(' + names.join(', ') + ')' : '';
        }

        /** 그 템플릿들 가운데 더 고를 수 없는 메인보드의 것. 그 메인보드가 빠지면 템플릿 규칙이 이 체크를 푼다. */
        function staleBoardTemplateNames(templateIds) {
            return templateIds
                .map(id => bsTemplateRows().find(row => row.dataset.templateId === String(id)))
                .filter(row => row && staleBoardIds.includes(row.dataset.boardModelId))
                .map(row => row.dataset.templateName);
        }

        /** 이름을 아는 메인보드는 이름으로, 영구 삭제돼 이름을 모르는 메인보드는 정의서 상세와 같은 '#id' 로 적는다. */
        function staleBoardLabel(id) {
            const chk = boardChecks().find(candidate => candidate.value === id);
            return savedBoardNames[id] || (chk ? chk.dataset.boardName : '#' + id);
        }

        /**
         * 골랐던 메인보드를 더 고를 수 없어 체크하지 않았다는 안내(수정 화면). 정의서의 뜻이 말없이 바뀌지 않게 한다.
         * templateIds 는 함께 빠질 템플릿을 찾을 목록이다. 템플릿 규칙이 체크를 풀기 전의 것을 넘긴다.
         */
        function refreshStaleBoardHint(templateIds) {
            const hint = document.getElementById('buBoardStaleHint');
            if (!hint) return;
            hint.hidden = staleBoardIds.length === 0;
            if (hint.hidden) return;
            const templates = staleBoardTemplateNames(templateIds);
            hint.querySelector('[data-stale-boards]').textContent = parenthesized(staleBoardIds.map(staleBoardLabel));
            hint.querySelector('[data-stale-templates]').textContent = parenthesized(templates);
            hint.querySelector('[data-stale-boards-only]').hidden = templates.length > 0;
            hint.querySelector('[data-stale-with-templates]').hidden = templates.length === 0;
        }

        /** 모델명에 검색어가 들어 있는가(대소문자 무시). 빈 검색어는 모두 맞는다. */
        function boardMatchesQuery(item) {
            const chk = item.querySelector('input[type="checkbox"]');
            return boardQuery === '' || (chk.dataset.boardName || '').toLowerCase().includes(boardQuery);
        }

        /**
         * 스크롤되는 칸 안에서 그 항목이 보이게 칸만 움직인다. scrollIntoView 는 문서 창까지 움직여,
         * 수정 화면이 열리자마자 메인보드 칸으로 내려가 버린다.
         */
        function revealInColumn(item) {
            const col = item.closest('.n-miller-col');
            const header = col.querySelector('.n-miller-col-header');
            const top = col.getBoundingClientRect().top + (header ? header.offsetHeight : 0);
            const bottom = col.getBoundingClientRect().bottom;
            const box = item.getBoundingClientRect();
            // 아래를 맞추되 항목의 위가 칸 머리 뒤로 들어가지는 않게 한다(칸보다 큰 항목은 위를 맞춘다)
            if (box.top < top) col.scrollTop -= top - box.top;
            else if (box.bottom > bottom) col.scrollTop += Math.min(box.bottom - bottom, box.top - top);
        }

        function showBoardDetail(boardId) {
            if (!buBoardPanel) return;
            boardItems().forEach(item => {
                const on = !!boardId && item.dataset.boardId === String(boardId);
                item.classList.toggle('n-miller-selected', on);
                const btn = item.querySelector('.n-miller-choice');
                if (on) btn.setAttribute('aria-current', 'true');
                else btn.removeAttribute('aria-current');
                if (on) revealInColumn(item);
            });
            buBoardPanel.querySelectorAll('.n-miller-detail-panel').forEach(panel => {
                panel.classList.toggle('active', !!boardId && panel.dataset.boardId === String(boardId));
            });
            const empty = buBoardPanel.querySelector('[data-board-empty]');
            if (empty) empty.classList.toggle('hidden', !!boardId);
        }

        function openBoardVendorPanel(vendor) {
            if (!buBoardPanel) return;
            openBoardVendor = vendor || '';
            boardVendorButtons().forEach(btn => {
                const on = btn.dataset.vendor === openBoardVendor;
                btn.classList.toggle('n-miller-selected', on);
                if (on) btn.setAttribute('aria-current', 'true');
                else btn.removeAttribute('aria-current');
            });
            buBoardPanel.querySelectorAll('.n-miller-version-panel').forEach(panel => {
                panel.classList.toggle('active', panel.dataset.vendor === openBoardVendor);
            });
        }

        /** 검색어를 적용한다. 맞는 모델이 없는 제조사는 숨기고, 조건이 걸린 동안 제조사 곁에 맞는 수를 보인다. 고른 체크는 건드리지 않는다. */
        function applyBoardQuery(value) {
            if (!buBoardPanel) return;
            boardQuery = (value || '').trim().toLowerCase();
            boardItems().forEach(item => { item.hidden = !boardMatchesQuery(item); });
            const visibleVendors = [];
            boardVendorButtons().forEach(btn => {
                const panel = buBoardPanel.querySelector('.n-miller-version-panel[data-vendor="' + UiUtil.cssEscape(btn.dataset.vendor) + '"]');
                const shown = Array.from(panel.querySelectorAll('.n-miller-item-choice')).filter(item => !item.hidden);
                btn.hidden = shown.length === 0;
                if (!btn.hidden) visibleVendors.push(btn.dataset.vendor);
                const count = btn.querySelector('[data-vendor-count]');
                count.hidden = boardQuery === '';
                count.textContent = '(' + shown.length + ')';
                // 사유 안내는 그 제조사에 지금 보이는 막힌 메인보드가 있을 때만 둔다
                const note = panel.querySelector('[data-board-block-note]');
                if (note) note.hidden = !shown.some(item => item.querySelector('input[type="checkbox"]').disabled);
            });
            const noMatch = buBoardPanel.querySelector('[data-board-no-match]');
            if (noMatch) noMatch.classList.toggle('hidden', visibleVendors.length > 0);
            if (!visibleVendors.includes(openBoardVendor)) openBoardVendorPanel(visibleVendors[0] || '');
            const open = boardItems().find(item => item.classList.contains('n-miller-selected'));
            if (open && (open.hidden || vendorOfBoard(open.dataset.boardId) !== openBoardVendor)) showBoardDetail('');
        }

        /** 고른 메인보드의 이름을 요약 줄에, 고른 여부를 상세의 '선택 여부' 칸에 맞춘다. */
        function refreshBoardChosenMarks() {
            if (!buBoardPanel) return;
            const chosen = chosenBoardIds();
            const summary = document.querySelector('[data-board-chosen-summary]');
            if (summary) {
                summary.hidden = chosen.length === 0;
                summary.textContent = summary.dataset.summaryPattern
                    .replace('{count}', String(chosen.length))
                    .replace('{names}', chosen.map(boardNameOf).join(', '));
            }
            buBoardPanel.querySelectorAll('.n-miller-detail-panel').forEach(panel => {
                const cell = panel.querySelector('[data-board-chosen-cell]');
                cell.textContent = '';
                if (chosen.includes(panel.dataset.boardId)) {
                    const badge = document.createElement('span');
                    badge.className = 'n-badge n-badge-blue';
                    badge.textContent = '선택';
                    cell.appendChild(badge);
                } else {
                    cell.textContent = '미선택';
                }
            });
        }

        /** 처음 한 번 연다. 고른 메인보드가 있으면 그 제조사와 상세를, 없으면 첫 제조사를 연다. */
        function openInitialBoardView() {
            if (!buBoardPanel) return;
            const first = chosenBoardIds()[0];
            const vendors = boardVendorButtons();
            openBoardVendorPanel(first ? vendorOfBoard(first) : (vendors[0] ? vendors[0].dataset.vendor : ''));
            showBoardDetail(first || '');
        }

        if (buBoardPanel) {
            // 제조사 = 모델 목록 열기. 모델명 자리 = 상세만 열기(체크는 바뀌지 않는다).
            buBoardPanel.addEventListener('click', e => {
                const vendorBtn = e.target.closest('.n-miller-item[data-vendor]');
                if (vendorBtn) {
                    openBoardVendorPanel(vendorBtn.dataset.vendor);
                    showBoardDetail('');
                    return;
                }
                const choice = e.target.closest('.n-miller-choice');
                if (choice) showBoardDetail(choice.closest('.n-miller-item-choice').dataset.boardId);
            });
            // 체크하거나 풀면 그 메인보드의 상세를 연다
            buBoardPanel.addEventListener('change', e => {
                const item = e.target.closest('.n-miller-item-choice');
                if (item) showBoardDetail(item.dataset.boardId);
            });
            UiUtil.onSearchEnter(boardSearch, applyBoardQuery);
        }

        function onBoardModelChange() {
            const boardId = singleBoardId();
            syncFirmwareSelect(buBios, boardId === null, boardId);
            syncFirmwareSelect(buBmc, boardId === null, boardId);
            refreshBoardRequiredHint();
            refreshBoardChosenMarks();
        }

        [buBios, buBmc].forEach(select => {
            if (select) select.addEventListener('change', () => setStaleFirmwareHint(select, false));
        });
        // 구울 BIOS 펌웨어가 바뀌면 고른 템플릿과의 관계를 다시 본다(지정 버전이면 줄마다 사유, U12).
        if (buBios) buBios.addEventListener('change', () => refreshBsTemplateRules());

        if (buBoardPanel) {
            buBoardPanel.addEventListener('change', onBoardModelChange);
            onBoardModelChange(); // 초기 상태(보드 없음 ⇒ 최신 버전 잠금) 정렬
            openInitialBoardView(); // 새 정의서는 첫 제조사를 연다. 수정 화면은 복원이 끝난 뒤 한 번 더 연다
        }

        /* ─────────────────────────── OS_INSTALLATION ─────────────────────────── */

        // OS · ISO 셀렉트(OS 는 OSName 별 optgroup). 선택 OS 옵션의 data-*(계열 · root SSH · 사용 중단)가 계열 블록의 재료다.
        const oiOsSelect = document.getElementById('oiOsSelect');
        // 설치 ISO 는 Miller 2 열(E4-1-b-2 사용자 결정) — 1 열 radio 가 값, n-miller-choice 버튼은 2 열 상세만 연다.
        const oiIsoMiller = document.querySelector('[data-iso-miller]');
        const oiLinuxBlock = document.getElementById('oiLinuxBlock');
        function selectedOsOption() {
            return oiOsSelect && oiOsSelect.value ? selectedOption(oiOsSelect) : null;
        }
        const oiDetailFields = document.getElementById('oiDetailFields');
        const oiDefaultPartitions = document.getElementById('oiDefaultPartitions');
        const oiPartitionTbody = document.querySelector('#oiPartitionTable tbody');
        const oiUserTbody = document.querySelector('#oiUserTable tbody');
        const oiUserGroup = document.getElementById('oiUserGroup');
        const oiEnvironmentList = document.getElementById('oiEnvironmentList');
        const oiEnvPlaceholder = document.getElementById('oiEnvPlaceholder');
        const oiPkgPlaceholder = document.getElementById('oiPkgPlaceholder');
        const oiAllowSshBox = document.getElementById('oiAllowSshBox');
        // E4-1-c-2 — Ubuntu OpenSSH: 서버를 설치하지 않으면 비밀번호 로그인 상자를 막고 곁 글자로 사유를 보인다(값은 그대로 둔다).
        const oiInstallSsh = document.getElementById('oiInstallSshServer');
        const oiAllowSshPassword = document.getElementById('oiAllowSshPassword');
        const oiSshPasswordReason = document.getElementById('oiSshPasswordReason');
        function syncSshPasswordLock() {
            if (!oiInstallSsh || !oiAllowSshPassword) return;
            oiAllowSshPassword.disabled = !oiInstallSsh.checked;
            if (oiSshPasswordReason) oiSshPasswordReason.hidden = oiInstallSsh.checked;
        }
        if (oiInstallSsh) oiInstallSsh.addEventListener('change', syncSshPasswordLock);
        const oiRootKeepWrap = document.getElementById('oiRootKeepWrap');
        const oiRootKeep = document.getElementById('oiRootKeep');
        const oiRootPassword = document.getElementById('oiRootPassword');
        // E4-1-a-2 — Windows 계열 블록(설치 이미지 · Administrator 비밀번호). 선택 OS 의 data-os-family 가 WINDOWS 일 때 열린다.
        const oiWindowsBlock = document.getElementById('oiWindowsBlock');
        const oiWindowsImage = document.getElementById('oiWindowsImage');
        const oiWindowsImagePrefillWarning = document.getElementById('oiWindowsImagePrefillWarning');
        const oiWinAdminPassword = document.getElementById('oiWinAdminPassword');
        const oiWinAdminKeepWrap = document.getElementById('oiWinAdminKeepWrap');
        const oiWinAdminKeep = document.getElementById('oiWinAdminKeep');
        // U4-1-1 v2 — RAID 구성 단계 카드(RAID 카드 + 디스크 묶음 규칙). 독립 단계라 OS 선택과 무관하게 동작한다.
        const rcRaidCard = document.getElementById('rcRaidCard');
        const rcRaidCardHint = document.getElementById('rcRaidCardHint');
        const rcRaidCardPrefillWarning = document.getElementById('rcRaidCardPrefillWarning');
        const rcDiskGroupTbody = document.querySelector('#rcDiskGroupTable tbody');
        // U4-1-2 — 볼륨 우선순위 표 · 안내
        const rcPriorityTbody = document.querySelector('#rcPriorityTable tbody');
        const rcAddPriority = document.getElementById('rcAddPriority');
        const rcResetPriority = document.getElementById('rcResetPriority');
        const rcPriorityHint = document.getElementById('rcPriorityHint');
        const rcPriorityPrefillWarning = document.getElementById('rcPriorityPrefillWarning');
        const rcNoOsCandidateHint = document.getElementById('rcNoOsCandidateHint');

        function osFamilyPanes() {
            return Array.from(form.querySelectorAll('#oiDetailFields section[data-os-family]'));
        }

        /* E4-1-b-2 — OS 를 고르거나 풀면 ISO 줄을 그 OS 로 다시 걸고(D-14) 계열 블록(Windows · 리눅스 · RHEL)을 바꾼다. */
        function onInstallOsChange() {
            const osId = oiOsSelect ? oiOsSelect.value : '';
            if (oiDetailFields) oiDetailFields.hidden = !osId;
            filterIsoOptions(osId);
            syncWindowsBlock();
            syncLinuxBlock();
            syncFirstUserSudo();
            refreshOsVolumeTargetHint();   // HF32 — Windows 설치 + RAID 없음 묶음 주의는 계열이 재료
        }

        /** 선택된 설치 OS 의 계열(옵션 data-os-family) — 미선택이면 ''. 판별자와 계열 블록 노출의 단일 출처. */
        function installOsFamily() {
            const opt = selectedOsOption();
            return opt ? (opt.dataset.osFamily || '') : '';
        }

        /** 리눅스 블록 · 계열 pane · root(RHEL 만) · root SSH 칸 — 계열이 바뀌면 숨는 칸의 값은 보내지 않는다. */
        function syncLinuxBlock() {
            const family = installOsFamily();
            const linux = family === 'RHEL_BASED' || family === 'DEBIAN_BASED';
            if (oiLinuxBlock) oiLinuxBlock.hidden = !linux;
            osFamilyPanes().forEach(pane => { pane.hidden = pane.dataset.osFamily !== family; });
            const rootGroup = document.getElementById('oiRootPasswordGroup');
            if (rootGroup) rootGroup.hidden = family !== 'RHEL_BASED';
            syncRootSshBox();
        }

        /** Rocky 10 root SSH 칸 — 표시 여부 SSOT 는 서버(옵션 data-root-ssh-supported = RhelRelease.supportsRootSshFlag, D-6). */
        function syncRootSshBox() {
            if (!oiAllowSshBox) return;
            const opt = selectedOsOption();
            const supported = !!opt && opt.dataset.rootSshSupported === 'true';
            oiAllowSshBox.hidden = !supported;
            if (!supported) {
                const chk = document.getElementById('oiAllowSshRoot');
                if (chk) chk.checked = false;
            }
        }

        /** Windows 블록 노출 — 계열이 바뀌면 이전 입력을 비워 다른 계열 payload 에 섞이지 않게 한다. */
        function syncWindowsBlock() {
            if (!oiWindowsBlock) return;
            const windows = installOsFamily() === 'WINDOWS';
            oiWindowsBlock.hidden = !windows;
            if (!windows) {
                if (oiWindowsImage) oiWindowsImage.value = '';
                if (oiWinAdminPassword) oiWinAdminPassword.value = '';
                if (oiWindowsImagePrefillWarning) oiWindowsImagePrefillWarning.hidden = true;
            }
        }

        const oiTzRegion = document.getElementById('oiTzRegion');
        const oiTzCity = document.getElementById('oiTzCity');

        /* ---- 타임존 2-select (사용자 확정 2026-07-12) — 값은 "대륙/도시" IANA 조합 ---- */

        /** 대륙 선택에 따라 도시 옵션을 필터하고, 기본(fallback) 도시를 선택한다. */
        function filterTzCities(preferredCity) {
            if (!oiTzRegion || !oiTzCity) return;
            const region = oiTzRegion.value;
            let first = null;
            oiTzCity.querySelectorAll('option[data-region]').forEach(opt => {
                const match = opt.dataset.region === region;
                opt.classList.toggle('unavailable', !match);
                opt.disabled = !match;
                if (match && first === null) first = opt.value;
            });
            const wanted = preferredCity != null ? preferredCity : (region === 'Asia' ? 'Seoul' : null);
            oiTzCity.value = '';
            if (wanted) oiTzCity.value = wanted;
            const chosen = selectedOption(oiTzCity);
            if ((!chosen || chosen.disabled) && first !== null) oiTzCity.value = first;
        }

        /** wire 조합값 — "Asia/Seoul". 미선택 방어는 Layer A(@NotBlank/@AssertTrue)가 받는다. */
        function tzValue() {
            if (!oiTzRegion || !oiTzCity || !oiTzCity.value) return '';
            return oiTzRegion.value + '/' + oiTzCity.value;
        }

        if (oiTzRegion) {
            oiTzRegion.addEventListener('change', () => filterTzCities(null));
            filterTzCities(null); // 초기 기본값 — Asia(서버 selected)/Seoul
        }

        /* ---- 설치 ISO (Miller 2 열) ---- */

        let chosenIsoValue = '';   // 확인 창 취소 때 되돌릴 기준 — 셀렉트의 data-deprecated-prev 와 같은 몫

        function isoItems() {
            return oiIsoMiller ? Array.from(oiIsoMiller.querySelectorAll('.n-miller-item-choice')) : [];
        }

        /** 그 ISO 가 지금 OS 의 묶음 안에 보이는가(묶음 단위로 숨긴다). */
        function isoVisible(item) {
            const group = item.closest('[data-iso-group]');
            return !!group && !group.hidden;
        }

        function isoItem(isoId) {
            return isoItems().find(item => item.dataset.isoId === String(isoId)) || null;
        }

        function chosenIsoId() {
            const radio = oiIsoMiller ? oiIsoMiller.querySelector('input[name="oiIsoRadio"]:checked') : null;
            return radio ? radio.value : '';
        }

        /** 2 열 상세의 '선택 여부' 칸 — 지금 보는 ISO 가 고른 ISO 인지. */
        function refreshIsoChosenCells() {
            if (!oiIsoMiller) return;
            const chosen = chosenIsoId();
            oiIsoMiller.querySelectorAll('.n-miller-detail-panel').forEach(panel => {
                const cell = panel.querySelector('[data-iso-chosen-cell]');
                if (!cell) return;
                cell.textContent = '';
                if (panel.dataset.isoId === chosen) {
                    const badge = document.createElement('span');
                    badge.className = 'n-badge n-badge-blue';
                    badge.textContent = '선택';
                    cell.appendChild(badge);
                } else {
                    cell.textContent = '미선택';
                }
            });
        }

        /** 2 열에 그 ISO 의 상세를 연다(고르기와 별개). 빈 값이면 빈 상태 안내. */
        function showIsoDetail(isoId) {
            if (!oiIsoMiller) return;
            isoItems().forEach(item => {
                const on = item.dataset.isoId === String(isoId);
                item.classList.toggle('n-miller-selected', on);
                const btn = item.querySelector('.n-miller-choice');
                if (btn) {
                    if (on) btn.setAttribute('aria-current', 'true');
                    else btn.removeAttribute('aria-current');
                }
            });
            oiIsoMiller.querySelectorAll('.n-miller-detail-panel').forEach(panel => {
                panel.classList.toggle('active', !!isoId && panel.dataset.isoId === String(isoId));
            });
            const empty = oiIsoMiller.querySelector('[data-iso-empty]');
            if (empty) empty.classList.toggle('hidden', !!isoId);
            refreshIsoChosenCells();
        }

        /** 그 ISO 를 값으로 확정한다(radio checked · 복원 기준 · 환경/그룹 가용 목록). */
        function setChosenIso(isoId) {
            const item = isoItem(isoId);
            const radio = item ? item.querySelector('input[type="radio"]') : null;
            if (radio) radio.checked = true;
            chosenIsoValue = radio ? radio.value : '';
            refreshIsoChosenCells();
            filterEnvironmentOptions();
            applyPackageGroupFilter();
        }

        /**
         * OS 가 바뀌면 그 OS 의 ISO 만 보이고 이전 선택 · 상세를 비운다(U2-4). 고를 수 있는 ISO 가 하나면 자동 선택.
         * 그 하나가 사용 중단 권고면 고르지 않는다(HF68). 사람이 고를 때 받는 확인 창을 스크립트가 건너뛰지 않게,
         * 운영자가 radio 를 눌러 확인 창을 거치게 둔다.
         */
        function filterIsoOptions(osId) {
            if (!oiIsoMiller) return;
            rememberIsoOfLeavingOs();
            oiIsoMiller.querySelectorAll('[data-iso-group]').forEach(group => {
                group.hidden = !osId || group.dataset.osId !== osId;
            });
            isoItems().forEach(item => {
                const radio = item.querySelector('input[type="radio"]');
                if (radio) radio.checked = false;
            });
            chosenIsoValue = '';
            const candidates = isoItems().filter(item => isoVisible(item) && item.dataset.blocked !== 'true');
            if (candidates.length === 1 && candidates[0].dataset.deprecated !== 'true') {
                setChosenIso(candidates[0].dataset.isoId);
                showIsoDetail(candidates[0].dataset.isoId);
            } else {
                showIsoDetail('');
                filterEnvironmentOptions();
                applyPackageGroupFilter();
            }
        }

        // OS 를 바꾸면 고른 ISO 가 비워진다. 사용 중단 OS 의 확인 창을 취소해 앞의 OS 로 돌아올 때 되살리려고,
        // 떠나는 OS 에서 고른 ISO 를 비우기 전에 적어 둔다(HF68). 고른 것이 없이 떠났으면 그 OS 의 기록을 지운다.
        const isoChosenUnderOs = new Map();

        function rememberIsoOfLeavingOs() {
            const leaving = oiIsoMiller.querySelector('[data-iso-group]:not([hidden])');
            if (!leaving) return;
            if (chosenIsoValue) isoChosenUnderOs.set(leaving.dataset.osId, chosenIsoValue);
            else isoChosenUnderOs.delete(leaving.dataset.osId);
        }

        /**
         * 사용 중단 OS 의 확인 창을 취소해 돌아온 OS 에서, 바꾸기 전에 골라 두었던 ISO 를 되살린다(HF68).
         * 확인 창은 다시 띄우지 않는다. 사용 중단 ISO 였다면 고를 때 이미 확인을 받았다.
         */
        function restoreIsoAfterOsRevert() {
            const isoId = oiOsSelect ? isoChosenUnderOs.get(oiOsSelect.value) : null;
            const item = isoId ? isoItem(isoId) : null;
            if (!item || !isoVisible(item) || item.dataset.blocked === 'true') return;
            setChosenIso(isoId);
            showIsoDetail(isoId);
        }

        if (oiIsoMiller) {
            // 버튼(항목의 radio 밖 자리) = 상세만. radio 는 바뀌지 않는다.
            oiIsoMiller.addEventListener('click', e => {
                const btn = e.target.closest('.n-miller-choice');
                if (!btn) return;
                showIsoDetail(btn.closest('.n-miller-item-choice').dataset.isoId);
            });
            // radio = 고르기. 사용 중단 ISO 면 BIOS · BMC 셀렉트와 같은 확인 창(confirmDeprecatedUse), 취소 시 이전 radio 로 복원.
            oiIsoMiller.addEventListener('change', e => {
                const radio = e.target;
                if (!(radio instanceof HTMLInputElement) || radio.name !== 'oiIsoRadio') return;
                const item = radio.closest('.n-miller-item-choice');
                const isoId = item.dataset.isoId;
                if (item.dataset.deprecated !== 'true') {
                    setChosenIso(isoId);
                    showIsoDetail(isoId);
                    return;
                }
                const prev = chosenIsoValue;
                const label = item.querySelector('.n-miller-version-label');
                confirmDeprecatedUse('ISO',
                    {name: label ? label.textContent.trim() : '', deprecatedAt: item.dataset.deprecatedAt, description: item.dataset.description},
                    function () {
                        setChosenIso(isoId);
                        showIsoDetail(isoId);
                    },
                    function () {
                        radio.checked = false;
                        if (prev) setChosenIso(prev);
                        else refreshIsoChosenCells();
                    });
            });
        }

        /** 설치 환경 radio 항목(label[data-env-option]) — 고른 것은 radio checked. */
        function environmentOptions() {
            return oiEnvironmentList ? Array.from(oiEnvironmentList.querySelectorAll('[data-env-option]')) : [];
        }

        function chosenEnvironmentOption() {
            return environmentOptions().find(opt => opt.querySelector('input[type="radio"]').checked) || null;
        }

        function chooseEnvironment(envId) {
            environmentOptions().forEach(opt => {
                const radio = opt.querySelector('input[type="radio"]');
                radio.checked = !opt.classList.contains('unavailable') && radio.value === String(envId);
            });
        }

        /** 설치 환경 항목 필터 — 가용 스코프는 선택된 ISO(data-iso-id, 사용자 확정 2026-07-11). */
        function filterEnvironmentOptions() {
            if (!oiEnvironmentList) return;
            const isoId = chosenIsoId();
            let visible = 0;
            environmentOptions().forEach(opt => {
                const match = !!isoId && opt.dataset.isoId === isoId;
                opt.classList.toggle('unavailable', !match);
                opt.querySelector('input[type="radio"]').checked = false;
                if (match) visible++;
            });
            if (oiEnvPlaceholder) {
                oiEnvPlaceholder.hidden = visible > 0;
                oiEnvPlaceholder.textContent = isoId
                    ? '이 ISO 에서 선택할 수 있는 설치 환경이 없습니다.'
                    : 'ISO 를 선택하면 설치 환경이 표시됩니다.';
            }
            // D-19 — ISO 의 기본 환경(comps 기본 표시)이 하나면 미리 고른다(설치 프로그램 기본값과 같게).
            const defaults = environmentOptions().filter(opt => !opt.classList.contains('unavailable') && opt.dataset.default === 'true');
            if (defaults.length === 1) defaults[0].querySelector('input[type="radio"]').checked = true;
        }

        /**
         * 패키지 그룹 체크박스 필터 — OS 뿐 아니라 선택된 설치 환경의 허용 목록(comps.xml 관계,
         * env option 의 data-group-ids)까지 반영한다. 환경 미선택 시 그룹은 전부 숨긴다
         * (그룹 가용성이 환경에 종속 — 서버 정합 가드와 동일 SSOT).
         */
        function applyPackageGroupFilter() {
            const isoId = chosenIsoId();
            const envOpt = chosenEnvironmentOption();
            const allowed = envOpt && envOpt.dataset.groupIds != null
                ? envOpt.dataset.groupIds.split(',').filter(Boolean)
                : null; // null = 환경 미선택
            let visible = 0;
            form.querySelectorAll('.n-pkg-group').forEach(row => {
                const chk = row.querySelector('input[type="checkbox"]');
                const match = !!isoId && row.dataset.isoId === isoId
                    && allowed !== null && !!chk && allowed.indexOf(chk.value) >= 0;
                row.classList.toggle('unavailable', !match);
                if (chk && !match) chk.checked = false;
                if (match) visible++;
            });
            if (oiPkgPlaceholder) {
                oiPkgPlaceholder.hidden = visible > 0;
                oiPkgPlaceholder.textContent = allowed !== null && visible === 0
                    ? '이 설치 환경에서 선택할 수 있는 패키지 그룹이 없습니다.'
                    : '설치 환경을 선택하면 선택 가능한 패키지 그룹이 표시됩니다.';
            }
            refreshPkgToggleAll();
        }

        /* ---- 패키지 그룹 전체 선택 토글 (사용자 지시) ---- */

        const oiPkgToggleAll = document.getElementById('oiPkgToggleAll');

        function visiblePkgChecks() {
            return Array.from(form.querySelectorAll('.n-pkg-group:not(.unavailable) input[type="checkbox"]'));
        }

        // 라벨이 곧 다음 동작: 하나라도 미선택이면 '전체 선택', 전부 선택돼 있으면 '전체 선택 해제'.
        function refreshPkgToggleAll() {
            if (!oiPkgToggleAll) return;
            const checks = visiblePkgChecks();
            oiPkgToggleAll.hidden = checks.length === 0;
            const allChecked = checks.length > 0 && checks.every(chk => chk.checked);
            oiPkgToggleAll.textContent = allChecked ? '전체 선택 해제' : '전체 선택';
            oiPkgToggleAll.dataset.mode = allChecked ? 'clear' : 'all';
        }

        if (oiPkgToggleAll) {
            oiPkgToggleAll.addEventListener('click', () => {
                const selectAll = oiPkgToggleAll.dataset.mode !== 'clear';
                visiblePkgChecks().forEach(chk => { chk.checked = selectAll; });
                refreshPkgToggleAll();
            });
            // 개별 체크 변화에도 라벨 동기화 — 패널 위임 listener.
            const pkgPanel = document.getElementById('oiPackageGroups');
            if (pkgPanel) pkgPanel.addEventListener('change', refreshPkgToggleAll);
        }

        if (oiOsSelect) oiOsSelect.addEventListener('change', onInstallOsChange);
        // 환경 선택이 바뀌면 허용 패키지 그룹이 달라진다(comps.xml 관계).
        if (oiEnvironmentList) oiEnvironmentList.addEventListener('change', applyPackageGroupFilter);

        /* ---- 파티션 행 ---- */

        // 마운트포인트-파일시스템 조합 제약 — 서버 LinuxPartitionRules 와 동일 표(단일 SSOT).
        // FIXED = 마운트포인트별 허용 집합, BLOCKED = 일반 행 금지(고정 전용 + 리눅스 설치 불가 NTFS).
        const FS_CONSTRAINT = {
            FIXED: {'/boot/efi': ['EFI', 'FAT32'], 'swap': ['SWAP']},
            BLOCKED: ['EFI', 'SWAP', 'FAT32', 'NTFS']
        };

        function applyFsConstraint(row) {
            const mountPoint = row.querySelector('.pMountPoint').value.trim();
            const fsSelect = row.querySelector('.pFileSystem');
            const allowed = FS_CONSTRAINT.FIXED[mountPoint] || null;
            Array.from(fsSelect.options).forEach(opt => {
                opt.disabled = allowed ? allowed.indexOf(opt.value) < 0 : FS_CONSTRAINT.BLOCKED.includes(opt.value);
            });
            if (allowed) {
                if (allowed.indexOf(fsSelect.value) < 0) fsSelect.value = allowed[0];
                // 허용이 1개뿐인 고정 마운트(swap)는 select 자체를 비활성 표시 — /boot/efi 는 EFI/FAT32 선택 가능.
                fsSelect.disabled = allowed.length === 1;
            } else {
                fsSelect.disabled = false;
                if (FS_CONSTRAINT.BLOCKED.includes(fsSelect.value)) {
                    fsSelect.value = 'EXT4';
                }
            }
        }

        /** grow 체크 시 크기 입력 비활성화 + 다른 행의 grow 해제 — 파티션이 놓이는 OS 영역 볼륨이 하나라 grow 도 하나(U4-1-3 D3). */
        function onGrowChange(checkbox) {
            const row = checkbox.closest('tr');
            const sizeInput = row.querySelector('.pSize');
            if (checkbox.checked) {
                sizeInput.disabled = true;
                sizeInput.value = '';
                sizeInput.classList.remove('has-error');
                oiPartitionTbody.querySelectorAll('tr').forEach(other => {
                    if (other === row) return;
                    const otherGrow = other.querySelector('.pGrow');
                    if (otherGrow.checked) {
                        otherGrow.checked = false;
                        other.querySelector('.pSize').disabled = false;
                    }
                });
            } else {
                sizeInput.disabled = false;
            }
            refreshOsVolumeTargetHint();
        }

        function addPartitionRow(data) {
            const row = cloneTemplateRow('tplPartitionRow');
            if (!row || !oiPartitionTbody) return;
            const d = data || {};
            row.querySelector('.pMountPoint').value = d.mountPoint || '';
            if (d.fileSystem) row.querySelector('.pFileSystem').value = d.fileSystem;
            row.querySelector('.pSizeUnit').value = d.sizeUnit || 'GB';
            const grow = !!d.isGrow;
            row.querySelector('.pGrow').checked = grow;
            const sizeInput = row.querySelector('.pSize');
            sizeInput.value = (!grow && d.size != null && d.size !== 0) ? d.size : '';
            sizeInput.disabled = grow;

            row.querySelector('.pMountPoint').addEventListener('input', () => applyFsConstraint(row));
            row.querySelector('.pGrow').addEventListener('change', e => onGrowChange(e.target));
            row.querySelector('.pSize').addEventListener('input', refreshOsVolumeTargetHint);
            row.querySelector('.pSizeUnit').addEventListener('change', refreshOsVolumeTargetHint);
            bindRowRemove(row);
            row.querySelector('[data-row-remove]').addEventListener('click', () => setTimeout(() => {
                refreshOsVolumeTargetHint();
                announceEdited(oiPartitionTbody);   // 줄이 지워진 뒤에 알린다. 지워진 줄에서는 사건이 폼에 닿지 않는다
            }, 0));
            oiPartitionTbody.appendChild(row);
            applyFsConstraint(row);
            refreshOsVolumeTargetHint();
        }

        /* ---- OS 설치 카드의 대상 볼륨 안내 (U4-1-3) — OsVolumeTargets.describe 의 네 분기 + 용량 하한을 DOM 으로 재현 ---- */
        const oiOsVolumeTargetKind = document.getElementById('oiOsVolumeTargetKind');
        const oiOsVolumeTargetCapacity = document.getElementById('oiOsVolumeTargetCapacity');
        // 문구는 서버가 SSOT(OsVolumeTargetKind · OsVolumeTarget.messageTemplates) — 템플릿을 받아 %d · %s 를 차례로 채운다(CP5 F-1).
        let OS_VOLUME_TARGET_MESSAGES = {};
        try { OS_VOLUME_TARGET_MESSAGES = JSON.parse(window.OS_VOLUME_TARGET_MESSAGES_JSON || '{}') || {}; }
        catch (e) { console.warn('[settingForm] osVolumeTargetMessagesJson 파싱 실패:', e); }
        function fillTemplate(template, args) {
            let i = 0;
            return String(template || '').replace(/%[ds]/g, () => String(args[i++] != null ? args[i - 1] : ''));
        }
        const MSG_PARTITIONS_OVER = 'OS 설치 파티션 크기 합이 OS 영역 볼륨의 최소 용량을 넘습니다. RAID 구성 묶음의 용량, 개수와 파티션 크기를 맞춰야 합니다.';
        const DISK_UNIT_BYTES = {GB: 1e9, TB: 1e12};                                   // DiskCapacityUnit — 십진
        const SIZE_UNIT_BYTES = {MB: 1048576, GB: 1073741824, TB: 1099511627776};      // SizeUnit — 이진(MiB · GiB · TiB)

        function raidCardActive() {
            const card = cardOf('RAID_CONFIGURATION');
            return !!card && !card.hidden;
        }
        /** 묶음 행 하나의 볼륨 유효 용량 하한(바이트) — DiskGroupRuleRequest.usableCapacityLowerBoundBytes 의 사본. 모르면 null. */
        function diskGroupLowerBound(row) {
            if (row.querySelector('.dgCapacityMode').value !== 'SPECIFIED') return null;
            const size = intOrNull(row.querySelector('.dgCapacitySize').value);
            const unit = row.querySelector('.dgCapacityUnit').value;
            if (size == null || size < 1 || !DISK_UNIT_BYTES[unit]) return null;
            const perDisk = size * DISK_UNIT_BYTES[unit];
            if (!rowBuildsRaid(row)) return perDisk;
            const levelOpt = selectedOption(row.querySelector('.dgLevel'));
            const count = intOrNull(row.querySelector('.dgCount').value);
            if (!levelOpt || count == null) return null;
            // RaidLevel.usableDisks — 계수 a · b 는 레벨 옵션 data-* 로 서버가 내린다(SSOT = enum)
            const usable = Math.floor(parseFloat(levelOpt.dataset.usableA || '0') * count + parseInt(levelOpt.dataset.usableB || '0', 10));
            return usable <= 0 ? null : perDisk * usable;
        }
        /** 묶음 요약 — OsVolumeTargets.summarize 와 같은 형태. */
        function diskGroupSummary(row) {
            const levelSel = row.querySelector('.dgLevel');
            const cap = row.querySelector('.dgCapacityMode').value === 'SPECIFIED'
                ? (row.querySelector('.dgCapacitySize').value || '?') + ' ' + row.querySelector('.dgCapacityUnit').value
                : '자동 탐지';
            // 모드 표기(개 · 개씩 · 개 이상)는 select 옵션 텍스트 = 서버 DiskCountMode.suffix 그대로(E3.5-7-a)
            const cnt = (row.querySelector('.dgCount').value || '?') + selectedOption(row.querySelector('.dgCountMode')).textContent;
            const card = selectedRaidCard();
            const level = !levelSel.value ? 'RAID 미구성'
                : selectedOption(levelSel).textContent + (rowAcceptsSpan(row, card) ? '(스팬당 ' + rowSpan(row) + '대)' : '');
            return [level,
                selectedOption(row.querySelector('.dgType')).textContent,
                selectedOption(row.querySelector('.dgTransport')).textContent, cap, cnt].join(', ');
        }
        /** 다섯 분기 판정(HF32) — {kind, ruleNo, summary, bound}. bound null = 모름. */
        function describeOsVolumeTarget() {
            if (!raidCardActive() || !rcDiskGroupTbody) return {kind: 'NONE'};
            const rows = diskGroupRows();
            if (!rows.length) return {kind: 'NONE'};
            const fixedIdx = rows.findIndex(r => r.querySelector('.dgRole').value === 'OS');
            const candidates = fixedIdx >= 0 ? [rows[fixedIdx]] : rows.filter(r => r.querySelector('.dgRole').value === 'BY_PRIORITY');
            if (!candidates.length) return {kind: 'NO_CANDIDATE'};
            // HF32 — 후보가 전부 RAID 없음(직결)이면 설치 디스크를 지목할 수 없다(RaidConfigurationRequest.osVolumeTargetKind 와 같은 분기)
            if (!candidates.some(rowBuildsRaid)) return {kind: 'NO_RAID_CANDIDATE'};
            let bound = Infinity;
            // E4-1-b-2 D-7 — RAID 미구성 후보는 OS 를 받지 않으므로 하한에서 뺀다(RaidConfigurationRequest.osVolumeCapacityLowerBoundBytes 와 같은 식).
            for (const r of candidates.filter(rowBuildsRaid)) {
                const b = diskGroupLowerBound(r);
                if (b == null) { bound = null; break; }
                bound = Math.min(bound, b);
            }
            return fixedIdx >= 0
                ? {kind: 'FIXED', ruleNo: fixedIdx + 1, summary: diskGroupSummary(rows[fixedIdx]), bound: bound}
                : {kind: 'BY_PRIORITY', bound: bound};
        }
        function fixedPartitionBytes() {
            let sum = 0;
            (oiPartitionTbody ? oiPartitionTbody.querySelectorAll('tr') : []).forEach(row => {
                if (row.querySelector('.pGrow').checked) return;
                const size = intOrNull(row.querySelector('.pSize').value) || 0;
                sum += size * (SIZE_UNIT_BYTES[row.querySelector('.pSizeUnit').value] || 0);
            });
            return sum;
        }
        function hasGrowPartition() {
            return !!oiPartitionTbody && Array.from(oiPartitionTbody.querySelectorAll('tr')).some(r => r.querySelector('.pGrow').checked);
        }
        function formatDecimal(bytes) {
            const trim = v => { const t = v.toFixed(1); return t.endsWith('.0') ? t.slice(0, -2) : t; };
            return bytes >= 1e12 ? trim(bytes / 1e12) + ' TB' : trim(bytes / 1e9) + ' GB';
        }
        function formatBinary(bytes) {
            const t = (bytes / 1073741824).toFixed(1);
            return (t.endsWith('.0') ? t.slice(0, -2) : t) + ' GiB';
        }
        /** 파티션 고정 합이 하한을 넘는가 — SettingSaveRequest.isPartitionsWithinOsVolume 의 사본(하한을 모르면 false). */
        function partitionsOverOsVolume() {
            const target = describeOsVolumeTarget();
            if (target.bound == null || !isFinite(target.bound)) return false;
            const fixed = fixedPartitionBytes();
            return hasGrowPartition() ? fixed >= target.bound : fixed > target.bound;
        }
        /** OS 설치를 막는 분기(서버 OsVolumeTargetKind.blocksOsInstall 의 목록 · HF32) — JS 는 판정 목록을 짓지 않고 받아 쓴다. */
        const OS_INSTALL_BLOCKING_KINDS = String(OS_VOLUME_TARGET_MESSAGES.BLOCKING_KINDS || '').split(',').filter(Boolean);
        function osInstallBlockedBy(kind) {
            return OS_INSTALL_BLOCKING_KINDS.indexOf(kind) >= 0;
        }
        /**
         * 제출 전 검사가 문장 없이 단 강조를 지운다(HF68). 사유를 안내 줄이 말하는 자리는 강조만 달기 때문에,
         * 안내 줄을 다시 계산한 자리가 조건이 풀렸을 때 이것을 부른다. 오류 문장이 붙은 강조는 다른 까닭의 것이라 남긴다.
         */
        function clearBareErrorMark(container) {
            if (!container || container.querySelector(':scope > .field-error-message')) return;
            container.classList.remove('has-error');
        }
        const oiOsVolumeRequirementHint = document.getElementById('oiOsVolumeRequirementHint');
        const rcWindowsPassthroughHint = document.getElementById('rcWindowsPassthroughHint');
        const rcVolumeLimitHint = document.getElementById('rcVolumeLimitHint');

        /**
         * HF32 — OS 설치 카드의 전제 안내(RAID 단계 없음 · 묶음 0 = NONE 만, OS 후보 문제는 RAID 카드의 rcNoOsCandidateHint 가 말한다)와
         * RAID 카드의 주의 둘(Windows + RAID 없음 묶음 · 규칙 수 > 카드 볼륨 상한). 주의 둘은 저장을 막지 않는다.
         */
        function refreshOsInstallPrerequisiteHints() {
            const target = describeOsVolumeTarget();
            if (oiOsVolumeRequirementHint) {
                const show = osInstallCardActive() && target.kind === 'NONE';
                oiOsVolumeRequirementHint.textContent = show ? (OS_VOLUME_TARGET_MESSAGES.NONE || '') : '';
                oiOsVolumeRequirementHint.hidden = !show;
                if (!show) clearBareErrorMark(oiOsVolumeRequirementHint);
            }
            const rows = raidCardActive() ? diskGroupRows() : [];
            if (rcWindowsPassthroughHint) {
                rcWindowsPassthroughHint.hidden = !(osInstallCardActive() && installOsFamily() === 'WINDOWS'
                    && rows.some(row => !rowBuildsRaid(row)));
            }
            if (rcVolumeLimitHint) {
                const card = selectedRaidCard();
                const raidRuleCount = rows.filter(rowBuildsRaid).length;
                const over = !!card && card.maxVolumes > 0 && raidRuleCount > card.maxVolumes;
                rcVolumeLimitHint.textContent = over
                    ? '규칙이 한 서버에서 모두 맞으면 볼륨이 ' + card.maxVolumes + '개를 넘어 실행 계획에서 거절됩니다.' : '';
                rcVolumeLimitHint.hidden = !over;
            }
        }

        function refreshOsVolumeTargetHint() {
            refreshOsInstallPrerequisiteHints();
            if (!oiOsVolumeTargetKind) return;
            const target = describeOsVolumeTarget();
            const M = OS_VOLUME_TARGET_MESSAGES;
            oiOsVolumeTargetKind.textContent = target.kind === 'FIXED'
                ? fillTemplate(M.FIXED, [target.ruleNo, target.summary])
                : (M[target.kind] || '');
            oiOsVolumeTargetKind.classList.toggle('is-danger', osInstallBlockedBy(target.kind));
            const hasTarget = target.kind === 'FIXED' || target.kind === 'BY_PRIORITY';
            oiOsVolumeTargetCapacity.hidden = !hasTarget;
            if (hasTarget) {
                const over = partitionsOverOsVolume();
                oiOsVolumeTargetCapacity.textContent = target.bound == null
                    ? (M.CAPACITY_UNKNOWN || '')
                    : fillTemplate(M.CAPACITY_FORMAT, [formatDecimal(target.bound), formatBinary(fixedPartitionBytes()),
                        hasGrowPartition() ? (M.GROW_SUFFIX || '') : '']) + (over ? (M.OVER_SUFFIX || '') : '');
                oiOsVolumeTargetCapacity.classList.toggle('is-danger', over);
            }
        }

        /** 기본 파티션 자동 생성 — GET /provisioning/setting/default-partitions?osName=... */
        async function loadDefaultPartitions() {
            const osOpt = selectedOsOption();
            if (!osOpt) return;
            if (oiPartitionTbody.children.length > 0 && window.ConfirmModal) {
                // close(→cleanup) 가 onConfirm 보다 먼저 돌므로 확인 여부는 beforeConfirm 에서 표시한다(watchDeprecatedSelect 와 같은 관용구).
                const proceed = await new Promise(resolve => {
                    let confirmed = false;
                    // 확인 창의 틀은 이 화면이 싣는 범용 틀(deprecatedUse) 하나다. 제목, 본문, 버튼 글자는 여는 쪽이 모두 덮어쓴다.
                    // 종전에는 이 화면에 없는 틀 이름을 불러 브라우저 기본 확인 창으로 떨어졌고, 확인해도 바뀌지 않았다(HF60 CP5).
                    window.ConfirmModal.open('deprecatedUse', {
                        title: '기본 파티션 자동 생성',
                        message: '지금 파티션 구성을 지우고 기본 파티션으로 바꿉니다.',
                        confirmLabel: '바꾸기',
                        beforeConfirm: () => { confirmed = true; },
                        afterOpen: () => () => resolve(confirmed),
                        onConfirm: () => { /* 확인 여부는 위에서 이미 넘겼다. 확인 창은 닫은 뒤 이 함수를 늘 부른다 */ }
                    });
                });
                if (!proceed) return;
            }

            const url = form.dataset.partitionsEndpoint
                + '?osName=' + encodeURIComponent(osOpt.dataset.osFamily || '');
            let resp;
            try {
                resp = await fetch(url, {headers: {'Accept': 'application/json'}});
            } catch (e) {
                if (window.ErrorModal) window.ErrorModal.show({message: '서버와 통신할 수 없습니다.', status: 0});
                return;
            }
            if (!resp.ok) {
                if (window.ErrorModal) await window.ErrorModal.fromResponse(resp, {fallback: '기본 파티션 정보를 불러오지 못했습니다.'});
                return;
            }
            const presets = await resp.json().catch(() => []);
            oiPartitionTbody.innerHTML = '';
            presets.forEach(p => addPartitionRow({
                mountPoint: p.mountPoint,
                fileSystem: p.fileSystem,
                size: p.size,
                sizeUnit: p.sizeUnit,
                isGrow: pickBool(p, 'isGrow', 'grow')
            }));
            announceEdited(oiPartitionTbody);
        }

        if (oiDefaultPartitions) oiDefaultPartitions.addEventListener('click', loadDefaultPartitions);
        const oiAddPartition = document.getElementById('oiAddPartition');
        if (oiAddPartition) oiAddPartition.addEventListener('click', () => addPartitionRow());

        /* ---- RAID 구성 단계 — RAID 카드 + 디스크 묶음 규칙 (U4-1-1 v2) ---- */

        // 판정 재료는 전부 서버가 준다 — 카드는 raidCardMetaJson(hasCache / supportedLevels / blockReasons / memberRules /
        // spanMemberRules). 이 JS 는 문구를 짓지 않고 읽어서 잠그기만 한다(SSOT = SupportedRaidLevels.blockReasonFor ·
        // RaidChipFamily.memberCountRule — 서버 DiskGroupRules 가 같은 표로 안전망, R17-1).
        const RAID_CARD_BY_ID = {};
        (function () {
            let groups = [];
            try { groups = JSON.parse(window.RAID_CARD_META_JSON || '[]'); }
            catch (e) { console.warn('[settingForm] raidCardMetaJson 파싱 실패:', e); }
            (groups || []).forEach(group => (group.cards || []).forEach(card => {
                RAID_CARD_BY_ID[String(card.id)] = card;
            }));
        })();
        const MSG_PICK_CARD_FIRST = 'RAID 카드를 먼저 선택해야 합니다.';
        const MSG_CARD_LOCKED = 'RAID 묶음이 있어 해제할 수 없습니다. 묶음의 레벨을 먼저 비워야 합니다.';
        const MSG_CARD_REQUIRED = 'RAID 를 구성하는 묶음이 있으므로 RAID 카드를 지정해야 합니다.';
        const MSG_HDD_NO_NVME = 'HDD 에는 NVMe 전송 방식이 없습니다.';
        // U4-1-2 — 역할 · 우선순위 문구. 서버 DiskGroupRules 7 · RaidConfigurationRequest.isVolumePriorityDistinct ·
        // SettingSaveRequest.isOsVolumeDeterminable 과 같은 뜻.
        const MSG_OS_FIXED_ELSEWHERE = '번 묶음이 이미 OS 영역으로 고정되어 있습니다. OS 영역은 한 묶음만 고정할 수 있습니다.';
        const MSG_NO_OS_CANDIDATE_WITH_INSTALL = 'OS 영역이 될 수 있는 묶음(OS 영역 고정 또는 우선순위에 따름)이 없어 OS 설치 단계와 함께 저장할 수 없습니다.';
        const MSG_NO_OS_CANDIDATE = 'OS 영역이 될 수 있는 묶음이 없습니다. OS 설치 단계가 없으면 정하지 않아도 됩니다.';
        const MSG_PRIORITY_DUPLICATE = '이미 있는 조합';
        const MSG_PRIORITY_EXHAUSTED = '종류와 전송의 조합 5가지를 모두 썼습니다. 행을 지운 뒤 추가해야 합니다.';
        const MSG_PRIORITY_EMPTY_WITH_INSTALL = 'OS 설치 단계가 있으면 OS 영역이 될 수 있는 묶음(OS 영역 고정, 또는 우선순위에 따름과 우선순위 행)이 있어야 합니다.';
        // 표 아래 상시 안내는 짧게 — 제출 시 붙는 오류(위 전문)와 같은 문장이 두 번 보이지 않게(CP5 O-1).
        const HINT_PRIORITY_EMPTY_WITH_INSTALL = 'OS 설치 단계가 있으므로 우선순위 행을 두거나 묶음 하나를 OS 영역으로 고정해야 저장됩니다.';
        const MSG_PRIORITY_EMPTY = '우선순위 행이 없으면 볼륨은 열거 순서대로 놓입니다.';
        const PRIORITY_VALID_COMBOS = 5; // 종류 2 × 전송 3 − HDD×NVMe
        let DEFAULT_VOLUME_PRIORITIES = [];
        try { DEFAULT_VOLUME_PRIORITIES = JSON.parse(window.DEFAULT_VOLUME_PRIORITIES_JSON || '[]') || []; }
        catch (e) { console.warn('[settingForm] defaultVolumePrioritiesJson 파싱 실패:', e); }

        function selectedRaidCard() {
            return rcRaidCard && rcRaidCard.value ? (RAID_CARD_BY_ID[rcRaidCard.value] || null) : null;
        }
        function diskGroupRows() {
            // E3.5-6 — VD 파라미터 서브 행(tr.dgVdRow)은 규칙 행이 아니다: 규칙 번호 · 조립 · 포섭 판정에서 제외
            return rcDiskGroupTbody ? Array.from(rcDiskGroupTbody.querySelectorAll('tr:not(.dgVdRow)')) : [];
        }
        /** 행이 RAID 를 구성하는가 — 레벨 값이 있으면 (OSInstallationRequest.requiresRaidCard 의 행 단위). */
        function rowBuildsRaid(row) {
            return !!row.querySelector('.dgLevel').value;
        }
        /** 이 행이 스팬을 받는가 — 카드가 그 레벨에 스팬 규칙을 실어 보냈을 때만(RaidChipFamily.acceptsSpan 의 결과). */
        function rowAcceptsSpan(row, card) {
            const level = row.querySelector('.dgLevel').value;
            return !!(card && level && card.spanMemberRules && card.spanMemberRules[level]);
        }
        function rowSpan(row) {
            return parseInt(row.querySelector('.dgSpan').value, 10) || 2;
        }
        /** 행의 디스크 수 규칙 {min, max, step, display} — RAID 를 구성하지 않거나 카드가 없으면 null(R17-1). */
        function rowMemberRule(row, card) {
            const level = row.querySelector('.dgLevel').value;
            if (!card || !level) return null;
            if (rowAcceptsSpan(row, card)) return card.spanMemberRules[level][String(rowSpan(row))] || null;
            return (card.memberRules || {})[level] || null;
        }
        /**
         * 개수 축이 규칙을 지키는가 — DiskCountRequirement.memberCountBlockReason 과 같은 진리표(드리프트 0):
         * '개' · '개씩' 은 n 이 볼륨 멤버 수라 하한 · 상한 · 단위 전부, '개 이상' 은 하한 · 상한만(단위는 계획 시점 그룹 크기).
         */
        function countAdmitted(rule, mode, n) {
            if (!rule || n == null) return true;
            const within = n >= rule.min && (rule.max == null || n <= rule.max);
            return mode === 'AT_LEAST' ? within : within && n % rule.step === 0;
        }
        /** 병기형 조사를 앞 글자로 해소한다(HF5 의 KoreanParticle — 서버 RaidLevel.objectParticle 과 같은 규칙: 5 → 를, 0·6·10 → 을). */
        function particles(text) {
            return window.KoreanParticle ? window.KoreanParticle.resolve(text) : text;
        }
        function setOptionState(opt, reason) {
            opt.disabled = !!reason;
            if (reason) opt.title = reason; else opt.removeAttribute('title');
        }

        /**
         * 진리표(plan D7) 를 한 번에 적용한다 — 카드 · 행 어느 쪽이 바뀌어도 이것 하나만 부른다.
         *  카드 미선택      → 각 행의 RAID 옵션 disabled(카드 먼저)
         *  카드 선택됨      → 못 만드는 레벨 disabled(blockReasons) · 개수 하한 = minimumDisks(hasCache)
         *  RAID 묶음 존재   → '선택 안 함' disabled · 그 레벨을 못 만드는 카드 옵션 disabled
         */
        function selectedExistingPolicy() {
            const checked = document.querySelector('input[name="rcExistingPolicyRadio"]:checked');
            return checked ? checked.value : null;
        }

        // E3.5-4 — 축 라디오 잠금. 판정 재료는 서버 @AssertTrue(existingPolicyPresentWhenRequired)와 같다
        // (RAID 를 구성하는 묶음 유무). 잠글 때 선택을 지우지는 않는다 — 값이 있어도 서버가 허용한다.
        function applyExistingPolicyLock(required) {
            document.querySelectorAll('input[name="rcExistingPolicyRadio"]')
                .forEach(radio => { radio.disabled = !required; });
            const lockHint = document.getElementById('rcExistingPolicyHint');
            if (lockHint) lockHint.hidden = required;
            applyDestroyWarning();
        }

        // 파괴 선택은 디스크 데이터 소실로 이어진다 — 선택 즉시 상시 경고(CP6 검수 반영).
        // 잠금 · pre-fill 경로는 applyExistingPolicyLock 이, 직접 클릭은 change 리스너가 부른다.
        function applyDestroyWarning() {
            const destroyWarning = document.getElementById('rcDestroyWarning');
            if (!destroyWarning) return;
            const anyRadio = document.querySelector('input[name="rcExistingPolicyRadio"]');
            destroyWarning.hidden = !anyRadio || anyRadio.disabled || selectedExistingPolicy() !== 'DESTROY';
        }

        // E3.5-4 규칙 8 미러 — DiskGroupRules.covers · countCovers 와 같은 진리표(드리프트 0). 개수 축 3×3(E3.5-7-a D3):
        // '개'(EXACT) 는 한 묶음만 가져가 남기므로 어떤 후행도 포섭하지 않는다 · '개씩'(EACH) 은 같은 n 의 '개씩' 만 ·
        // '개 이상'(AT_LEAST) 은 n ≤ m 인 모든 후행. 겹침(후행 흘림)은 막지 않고 완전 포섭만 알린다.
        function coversRule(prior, later) {
            if (prior.diskType !== 'AUTO' && prior.diskType !== later.diskType) return false;
            if (prior.transport !== 'AUTO' && prior.transport !== later.transport) return false;
            if (prior.capacity.mode === 'SPECIFIED') {
                if (later.capacity.mode !== 'SPECIFIED'
                    || prior.capacity.size !== later.capacity.size
                    || prior.capacity.unit !== later.capacity.unit) return false;
            }
            switch (prior.count.mode) {
                case 'EXACT': return false;
                case 'EACH': return later.count.mode === 'EACH' && prior.count.value === later.count.value;
                default: return prior.count.value <= later.count.value;   // AT_LEAST
            }
        }

        /**
         * 규칙 8 판정 — {unreachable: Set<행 index>, message}. 문구는 첫 발견 쌍만(서버 unreachableRule 의 400 문장과
         * 같은 모양) · 색상은 피포섭 행 전부(CP6 검수). 다섯 축이 완전히 같은 쌍은 규칙 4(중복)의 몫이라 여기서 뺀다 —
         * 서버 validate 도 같은 순서(중복 → 규칙 8)로 보므로 화면이 말하는 이유와 서버가 거절하는 이유가 같아진다(CP5 F-3).
         */
        function unreachableDiskGroupFindings() {
            const rows = diskGroupRows();
            const groups = buildDiskGroups();
            const identities = rows.map(diskGroupIdentity);
            let message = null;
            const unreachable = new Set();
            for (let j = 1; j < groups.length; j++) {
                for (let i = 0; i < j; i++) {
                    if (identities[i] === identities[j]) continue;
                    if (coversRule(groups[i], groups[j])) {
                        unreachable.add(j);
                        if (!message) message = (j + 1) + '번 묶음은 ' + (i + 1) + '번 묶음에 가려 도달할 수 없습니다. 순서를 바꾸거나 조건을 좁혀야 합니다.';
                        break;
                    }
                }
            }
            return {unreachable: unreachable, message: message};
        }

        function applyUnreachableFindings() {
            const findingsHint = document.getElementById('rcUnreachableHint');
            if (!findingsHint) return;
            const found = unreachableDiskGroupFindings();
            diskGroupRows().forEach((row, idx) => row.classList.toggle('is-unreachable', found.unreachable.has(idx)));
            findingsHint.hidden = !found.message;
            findingsHint.textContent = found.message || '';
        }

        function applyDiskGroupConstraints() {
            if (!rcRaidCard) return;
            const card = selectedRaidCard();
            const raidRows = diskGroupRows().filter(rowBuildsRaid);
            applyExistingPolicyLock(raidRows.length > 0);   // E3.5-4 축 잠금(UI 1차 차단)
            applyUnreachableFindings();                     // E3.5-4 규칙 8 미러
            // E3.5-6 — VD 파라미터 잠금 진리표: 지원 계열(supportsVdParameters) × RAID 구성 행에서만
            const vdSupported = !!(card && card.supportsVdParameters);
            diskGroupRows().forEach(row => applyVdParamsLock(row, vdSupported));

            // 1) 카드 select 의 옵션 잠금
            Array.from(rcRaidCard.options).forEach(opt => {
                if (opt.hasAttribute('data-none')) {
                    setOptionState(opt, raidRows.length ? MSG_CARD_LOCKED : null);
                    return;
                }
                const meta = RAID_CARD_BY_ID[opt.value];
                if (!meta) return;
                let reason = null;
                raidRows.some(row => {
                    const level = row.querySelector('.dgLevel').value;
                    if ((meta.supportedLevels || []).indexOf(level) >= 0) return false;
                    reason = particles((diskGroupRows().indexOf(row) + 1) + '번 묶음의 ' + level + ' 을(를) 만들 수 없는 카드입니다.');
                    return true;
                });
                setOptionState(opt, reason);
            });

            // 2) 각 행 — 순위 · 레벨 옵션 · 개수 하한 · 용량 입력 표시
            diskGroupRows().forEach((row, i) => {
                row.querySelector('.dgRank').textContent = String(i + 1); // 순위 열(E3.5-7-a) — 행 순서 = 적용 순서의 명시
                const levelSel = row.querySelector('.dgLevel');
                Array.from(levelSel.options).forEach(opt => {
                    if (!opt.value) { setOptionState(opt, null); return; }
                    if (!card) { setOptionState(opt, MSG_PICK_CARD_FIRST); return; }
                    setOptionState(opt, (card.blockReasons || {})[opt.value] || null);
                });
                applyMemberCountLock(row, card);
                // 종류 ↔ 전송 정합 — HDD 에는 NVMe 전송이 없다(DiskGroupRules 6 · CP7 검수). SAS SSD 는 실재하므로 막지 않는다.
                const typeSel = row.querySelector('.dgType');
                const transportSel = row.querySelector('.dgTransport');
                Array.from(transportSel.options).forEach(opt => {
                    setOptionState(opt, typeSel.value === 'HDD' && opt.value === 'NVME' ? MSG_HDD_NO_NVME : null);
                });
                transportSel.classList.toggle('has-error', typeSel.value === 'HDD' && transportSel.value === 'NVME');
                const capAuto = row.querySelector('.dgCapacityMode').value !== 'SPECIFIED';
                row.querySelector('.dgCapacityValue').hidden = capAuto; // '지정' 일 때만 아래 줄에 값 · 단위
            });

            // 2-b) 동일 규칙 중복 — 다섯 축이 같은 행을 강조하고 사유를 적는다(DiskGroupRules 4 의 1차 차단, CP5 C5 보강).
            markDuplicateDiskGroups();

            // 2-c) 역할(U4-1-2) — OS 영역 고정은 한 묶음만(DiskGroupRules 7): 어떤 행이 OS 면 다른 행의 OS 옵션을 잠근다.
            const osRow = diskGroupRows().find(row => row.querySelector('.dgRole').value === 'OS') || null;
            const osRowNo = osRow ? diskGroupRows().indexOf(osRow) + 1 : 0;
            diskGroupRows().forEach(row => {
                const roleSel = row.querySelector('.dgRole');
                const osOpt = roleSel.querySelector('option[value="OS"]');
                if (osOpt) setOptionState(osOpt, osRow && row !== osRow ? osRowNo + MSG_OS_FIXED_ELSEWHERE : null);
            });
            // OS 후보(OS 고정 · 우선순위에 따름)가 하나도 없거나(NO_CANDIDATE) 후보가 전부 RAID 없음이면(NO_RAID_CANDIDATE · HF32) 안내 —
            // OS 설치 카드가 있으면 저장이 막힌다(isOsVolumeDeterminable). 문구는 서버 OsVolumeTargetKind 가 SSOT.
            if (rcNoOsCandidateHint) {
                const kind = describeOsVolumeTarget().kind;
                const text = kind === 'NO_CANDIDATE'
                    ? (osInstallCardActive() ? MSG_NO_OS_CANDIDATE_WITH_INSTALL : MSG_NO_OS_CANDIDATE)
                    : (kind === 'NO_RAID_CANDIDATE' && osInstallCardActive() ? (OS_VOLUME_TARGET_MESSAGES.NO_RAID_CANDIDATE || '') : '');
                // 이 줄이 저장을 막는 사유를 붉게 말하는 동안만 묶음 표의 강조가 뜻이 있다.
                const blocking = !!text && osInstallCardActive();
                rcNoOsCandidateHint.textContent = text;
                rcNoOsCandidateHint.classList.toggle('is-danger', blocking);
                rcNoOsCandidateHint.hidden = !text;
                // 제출이 막혀 묶음 표에 단 강조는 이 줄과 함께 푼다. 다음 제출까지 남으면 사유는 사라졌는데 표만 붉다.
                // 묶음이 하나도 남지 않으면 사유가 OS 설치 카드의 안내로 옮겨 가므로 그때도 푼다(HF68 CP5 O-1).
                if (!blocking) clearBareErrorMark(form.querySelector('[data-error-field="diskGroups"]'));
            }
            applyPriorityConstraints();


            // 3) 카드 select 아래 안내 — 카드가 없는데 RAID 묶음이 있으면(pre-fill 소실 등) 요구 사실을 보인다
            if (rcRaidCardHint) {
                const needsCard = !card && raidRows.length > 0;
                rcRaidCardHint.textContent = needsCard ? MSG_CARD_REQUIRED : '';
                rcRaidCardHint.hidden = !needsCard;
            }
            refreshOsVolumeTargetHint(); // OS 설치 카드의 대상 볼륨 안내(U4-1-3) — 역할 · 용량 · 개수 · 행 추가/삭제 · 카드 유무가 재료
        }

        /** 다섯 축의 정규 표기 — 서버 DiskGroupRules.identity 와 같은 축을 본다. */
        /**
         * 개수 셀 잠금 · 둘째 줄(R17-1) — 규칙(min · max · step)을 input 속성 · placeholder 로 알리고(셀 안 상시 문구 없음 — CP7 검수),
         * 스팬을 받는 행이면 스팬 select 와 구성 미리보기를 보인다. 문구는 서버 MemberCountRule.display 를 그대로 쓴다.
         */
        function applyMemberCountLock(row, card) {
            const countInput = row.querySelector('.dgCount');
            const mode = row.querySelector('.dgCountMode').value;
            const value = intOrNull(countInput.value);
            const rule = rowBuildsRaid(row) ? rowMemberRule(row, card) : null;
            countInput.min = String(rule ? rule.min : 1);
            if (rule && rule.max != null) countInput.max = String(rule.max); else countInput.removeAttribute('max');
            countInput.step = String(rule && mode !== 'AT_LEAST' ? rule.step : 1);
            countInput.placeholder = rule ? rule.display : '1';
            countInput.title = rule ? '구성 대수: ' + rule.display : '';
            countInput.classList.toggle('has-error', !countAdmitted(rule, mode, value));

            const acceptsSpan = rowBuildsRaid(row) && rowAcceptsSpan(row, card);
            const spanLine = row.querySelector('.dgSpanLine');
            spanLine.hidden = !acceptsSpan;
            if (acceptsSpan) {
                // '개' · '개씩' 이면 n 을 못 만드는 스팬 옵션을 잠근다 — 사유 = 그 스팬의 규칙 표기
                const bySpan = card.spanMemberRules[row.querySelector('.dgLevel').value];
                Array.from(row.querySelector('.dgSpan').options).forEach(opt => {
                    const spanRule = bySpan[opt.value];
                    const blocked = mode !== 'AT_LEAST' && value != null && !countAdmitted(spanRule, mode, value);
                    setOptionState(opt, blocked ? '스팬당 ' + opt.value + '대: ' + spanRule.display : null);
                });
            }
            const preview = row.querySelector('.dgCountPreview');
            const text = memberCountPreview(row, rule, mode, value, acceptsSpan);
            preview.hidden = !text;
            preview.textContent = text || '';
            preview.classList.toggle('is-danger', !countAdmitted(rule, mode, value));   // 기존 .n-hint.is-danger(도달 불가 안내와 공용)
        }
        /**
         * 구성 미리보기 한 줄 — 개수가 규칙을 어기면 그 규칙(값을 넣으면 placeholder 가 사라져 이유가 title 에만 남는다 — CP5 O-1),
         * 스팬 행은 스팬 수, 스팬을 받지 않는 RAID10 은 '스팬 지정 없음' 안내.
         */
        function memberCountPreview(row, rule, mode, value, acceptsSpan) {
            if (!rule) return '';
            if (!countAdmitted(rule, mode, value)) return '구성 대수: ' + rule.display;
            if (acceptsSpan) {
                const span = rowSpan(row);
                if (mode === 'AT_LEAST') return '→ 그룹 크기 ÷ ' + span + ' = 스팬 수 (' + rule.display + ')';
                return value != null && countAdmitted(rule, mode, value)
                    ? '→ 스팬 ' + (value / span) + '개 × ' + span + '대' : '';
            }
            return row.querySelector('.dgLevel').value === 'RAID10' ? '스팬 미지정, 구성 대수 ' + rule.display : '';
        }

        function diskGroupIdentity(row) {
            const capMode = row.querySelector('.dgCapacityMode').value;
            return [
                row.querySelector('.dgLevel').value || 'null',
                row.querySelector('.dgType').value,
                row.querySelector('.dgTransport').value,
                capMode === 'SPECIFIED'
                    ? (row.querySelector('.dgCapacitySize').value || '') + row.querySelector('.dgCapacityUnit').value
                    : 'AUTO',
                row.querySelector('.dgCountMode').value + ':' + (row.querySelector('.dgCount').value || '')
            ].join('|');
        }

        /** 같은 규칙인 행 쌍을 찾아 [{row, sameAsNo}] 로 돌려주고, 행의 레벨 select 에 has-error 를 칠한다. */
        function markDuplicateDiskGroups() {
            const seen = new Map();
            const duplicates = [];
            diskGroupRows().forEach((row, i) => {
                const key = diskGroupIdentity(row);
                const levelSel = row.querySelector('.dgLevel');
                if (seen.has(key)) {
                    duplicates.push({row: row, no: i + 1, sameAsNo: seen.get(key)});
                    levelSel.classList.add('has-error');
                    levelSel.title = (i + 1) + '번 묶음이 ' + seen.get(key) + '번 묶음과 같은 규칙입니다.';
                } else {
                    seen.set(key, i + 1);
                    levelSel.classList.remove('has-error');
                    levelSel.removeAttribute('title');
                }
            });
            return duplicates;
        }

        function addDiskGroupRow(data) {
            const row = cloneTemplateRow('tplDiskGroupRow');
            if (!row || !rcDiskGroupTbody) return;
            const d = data || {};
            row.querySelector('.dgLevel').value = d.raidLevel || '';
            if (d.diskType) row.querySelector('.dgType').value = d.diskType;
            if (d.transport) row.querySelector('.dgTransport').value = d.transport;
            const cap = d.capacity || {};
            row.querySelector('.dgCapacityMode').value = cap.mode === 'SPECIFIED' ? 'SPECIFIED' : 'AUTO';
            row.querySelector('.dgCapacitySize').value = cap.size != null ? cap.size : '';
            if (cap.unit) row.querySelector('.dgCapacityUnit').value = cap.unit;
            const cnt = d.count || {};
            row.querySelector('.dgCount').value = cnt.value != null ? cnt.value : '';
            if (cnt.mode) row.querySelector('.dgCountMode').value = cnt.mode;
            // 스팬(R17-1) — 저장본 값으로 채운다. 없으면(구 저장본 · 다른 레벨) 템플릿 기본 2 가 그대로 보인다.
            if (d.drivesPerSpan != null) row.querySelector('.dgSpan').value = String(d.drivesPerSpan);
            // 역할(U4-1-2) — 저장본에 없으면(구 payload) '우선순위에 따름'. 스펙 축이 아니라 해석 규칙이라 기본값이 정당하다.
            row.querySelector('.dgRole').value = d.role || 'BY_PRIORITY';
            // RAID 없음 묶음의 개수는 '1개 이상'(제약 없음 = 그 스펙 디스크 각각이 볼륨)이 중립값이라 비어 있으면 채운다 —
            // 디스크 스펙(종류 · 전송 · 용량)에는 기본값을 두지 않는다(E16). 사용자는 언제든 고칠 수 있다.
            defaultCountForNoRaid(row);

            ['.dgLevel', '.dgCapacityMode', '.dgCount', '.dgCountMode', '.dgType', '.dgTransport', '.dgCapacitySize', '.dgCapacityUnit', '.dgRole', '.dgSpan']
                .forEach(sel => row.querySelector(sel).addEventListener('change', applyDiskGroupConstraints));
            row.querySelector('.dgCount').addEventListener('input', applyDiskGroupConstraints);
            // 사용자가 개수 · 모드를 직접 만지면 자동값 표식을 지운다 — 이후 레벨 변경이 그 값을 되돌리지 않는다
            row.querySelector('.dgCount').addEventListener('input', () => delete row.dataset.countDefaulted);
            row.querySelector('.dgCountMode').addEventListener('change', () => delete row.dataset.countDefaulted);
            row.querySelector('.dgLevel').addEventListener('change', () => { defaultCountForNoRaid(row); applyDiskGroupConstraints(); });
            bindDiskGroupDrag(row);
            bindRowRemove(row);
            row.querySelector('[data-row-remove]').addEventListener('click', () => setTimeout(applyDiskGroupConstraints, 0));
            rcDiskGroupTbody.appendChild(row);
            attachVdParamsRow(row, d.vdParameters);   // E3.5-6 — 서브 행은 본 행 바로 뒤
            applyDiskGroupConstraints();
        }

        /* ── E3.5-6 VD 파라미터 서브 행 ─────────────────────────────────────
           본 행 바로 뒤 tr.dgVdRow(기본 접힘). 축마다 값이 항상 있다 — 템플릿의 selected 옵션이 서버 enum 의
           DEFAULT(9361-8i HII 기본값)이고, 고르지 않은 축도 그 값으로 명시 전송된다(2026-09-02 미지정 폐지).
           값 잠금(Q1 판정): 지원 밖(카드 미지원 · RAID 없음)이면 화면 값은 보존하고 전송에서만 제외한다 —
           서버 가드(규칙 9)는 direct POST 방어. */
        const VD_AXES = ['vdStripSize', 'vdReadPolicy', 'vdWritePolicy', 'vdIoPolicy',
                         'vdAccessPolicy', 'vdDriveCache', 'vdBackgroundInit', 'vdInitialization'];
        const VD_FIELDS = ['stripSize', 'readPolicy', 'writePolicy', 'ioPolicy',
                           'accessPolicy', 'driveCache', 'backgroundInit', 'initialization'];

        function attachVdParamsRow(row, saved) {
            const vdRow = cloneTemplateRow('tplVdParamsRow');
            if (!vdRow) return;
            row._vdRow = vdRow;
            row.parentNode.insertBefore(vdRow, row.nextSibling);
            VD_AXES.forEach((cls, i) => {
                const sel = vdRow.querySelector('.' + cls);
                // 저장값이 있으면 복원, 없으면 템플릿의 selected(HII 기본값)가 그대로 선다. 선택지에 없는 값은 기본값으로 둔다.
                const v = saved && saved[VD_FIELDS[i]];
                if (v && sel.querySelector('option[value="' + v + '"]')) sel.value = v;
                sel.addEventListener('change', applyDiskGroupConstraints);
            });
            const toggle = row.querySelector('.dgVdToggle');
            toggle.addEventListener('click', () => { vdRow.hidden = !vdRow.hidden; });
            row.querySelector('[data-row-remove]').addEventListener('click', () => vdRow.remove());
        }

        /** 드래그 뒤 서브 행을 제 본 행 뒤로 재정렬 — RowDrag 는 본 행만 옮긴다. */
        function reattachVdRows() {
            diskGroupRows().forEach(row => {
                if (row._vdRow && row.nextSibling !== row._vdRow) {
                    row.parentNode.insertBefore(row._vdRow, row.nextSibling);
                }
            });
        }

        /** 템플릿의 selected 옵션 = 서버 enum 의 DEFAULT(HII 기본값) — 배지 · SSD 잠금 되돌림의 기준. */
        function vdDefaultOf(sel) {
            const opt = Array.from(sel.options).find(o => o.defaultSelected);
            return opt ? opt.value : '';
        }

        /** 기본값과 다른 축 수 — ⚙ 배지의 숫자. 0 이면 8축 전부 HII 기본값으로 전송된다. */
        function vdChangedCount(row) {
            if (!row._vdRow) return 0;
            return VD_AXES.filter(cls => {
                const sel = row._vdRow.querySelector('.' + cls);
                return sel && sel.value !== vdDefaultOf(sel);
            }).length;
        }

        /** 행의 VD 파라미터 전송값 — 지원 계열 × RAID 구성 행이면 8축 전부(기본값 포함) 명시, 잠금이면 null(축 없음). */
        function vdParametersOf(row, cardSupports) {
            if (!cardSupports || !rowBuildsRaid(row) || !row._vdRow) return null;
            const out = {};
            VD_AXES.forEach((cls, i) => { out[VD_FIELDS[i]] = row._vdRow.querySelector('.' + cls).value; });
            return out;
        }

        function applyVdParamsLock(row, cardSupports) {
            const toggle = row.querySelector('.dgVdToggle');
            if (!toggle) return;
            const usable = cardSupports && rowBuildsRaid(row);
            toggle.disabled = !usable;
            // 잠금 사유는 래퍼의 data-tooltip(프로젝트 tooltip) — 네이티브 title 을 쓰지 않는다(CP6 검수)
            const wrap = toggle.closest('.dgVdToggleWrap');
            if (wrap) {
                if (usable) delete wrap.dataset.tooltip;
                else wrap.dataset.tooltip = rowBuildsRaid(row)
                    ? '이 카드 계열은 VD 파라미터를 지원하지 않습니다.'
                    : 'RAID 를 구성하지 않는 묶음에는 지정할 수 없습니다.';
            }
            if (!usable && row._vdRow) row._vdRow.hidden = true;   // 값은 보존 — 전송만 제외(Q1)
            // Drive Cache — SSD 묶음은 카드가 Unchanged 고정(CP6 검수): 기본값(Unchanged)으로 되돌리고 잠근다(서버 규칙 9 와 같은 판정)
            if (row._vdRow) {
                const dc = row._vdRow.querySelector('.vdDriveCache');
                const ssd = row.querySelector('.dgType').value === 'SSD';
                dc.disabled = ssd;
                if (ssd) dc.value = vdDefaultOf(dc);
                dc.title = ssd ? 'SSD 볼륨의 Drive Cache 는 카드가 Unchanged 로 고정합니다.' : '';
            }
            const badge = row.querySelector('.dgVdBadge');
            if (badge) {
                const n = vdChangedCount(row);
                badge.hidden = !(usable && n > 0);
                badge.textContent = n;
            }
        }

        function defaultCountForNoRaid(row) {
            const countInput = row.querySelector('.dgCount');
            const modeSel = row.querySelector('.dgCountMode');
            if (rowBuildsRaid(row)) {
                // 신규 행은 레벨이 'RAID 없음' 으로 시작해 자동값(1 · 개 이상)을 받는다. 레벨을 RAID 로 바꾸는 순간 그 자동값을
                // 물려주면 기본이 '개 이상' 이 된다(CP5 F-1) — 사용자가 손대지 않은 자동값이면 첫 옵션 '개' + 빈 개수로 되돌린다(D1).
                if (row.dataset.countDefaulted === 'noraid') {
                    countInput.value = '';
                    modeSel.selectedIndex = 0;
                    delete row.dataset.countDefaulted;
                }
                return;
            }
            if (countInput.value.trim() !== '') return;
            countInput.value = '1';
            modeSel.value = 'AT_LEAST';
            row.dataset.countDefaulted = 'noraid';
        }

        /* 행 순서 — 맨 앞 ☰ 핸들을 끌어 옮긴다. 묶음 번호(N번)와 중복 판정이 순서를 따르므로 놓은 뒤
           진리표를 다시 적용한다. 드래그 자체의 구현은 공용 모듈(global/row-drag.js)이 갖는다 — 펌웨어
           버전 목록(E2-1-a)과 같은 조작감을 쓰기 위해 E2-1-a 에서 끌어올렸다. */
        function bindDiskGroupDrag(row) {
            bindRowDrag(row, rcDiskGroupTbody, () => { reattachVdRows(); applyDiskGroupConstraints(); });
        }
        /** 표 공용 행 드래그 — 묶음 표(U4-1-1)와 우선순위 표(U4-1-2)가 같은 공용 모듈을 쓴다. */
        function bindRowDrag(row, tbody, onDrop) {
            RowDrag.bind({
                item: row, container: tbody, itemSelector: 'tr',
                handle: '.dgHandle', payload: 'setting-row', onDrop: onDrop
            });
        }

        function buildDiskGroups() {
            const card = selectedRaidCard();
            const vdSupported = !!(card && card.supportsVdParameters);
            return diskGroupRows().map(row => {
                const capMode = row.querySelector('.dgCapacityMode').value;
                return {
                    raidLevel: row.querySelector('.dgLevel').value || null,
                    diskType: row.querySelector('.dgType').value,
                    transport: row.querySelector('.dgTransport').value,
                    capacity: capMode === 'SPECIFIED'
                        ? {mode: 'SPECIFIED', size: intOrNull(row.querySelector('.dgCapacitySize').value), unit: row.querySelector('.dgCapacityUnit').value}
                        : {mode: 'AUTO', size: null, unit: null},
                    count: {mode: row.querySelector('.dgCountMode').value, value: intOrNull(row.querySelector('.dgCount').value)},
                    role: row.querySelector('.dgRole').value,
                    vdParameters: vdParametersOf(row, vdSupported),   // E3.5-6 — 지원 계열 × RAID 행은 8축 명시, 잠금이면 null
                    // R17-1 — 스팬 줄이 보이는 행만 싣는다. 숨긴 행(레벨 · 카드 변경)은 빼서 서버 규칙 10 에 걸릴 값을 만들지 않는다
                    drivesPerSpan: rowAcceptsSpan(row, card) ? rowSpan(row) : null
                };
            });
        }

        /* ---- 볼륨 우선순위 표 (U4-1-2) — 행 순서 = 우선순위. 종류 · 전송 · 용량 순서 ---- */
        function priorityRows() {
            return rcPriorityTbody ? Array.from(rcPriorityTbody.querySelectorAll('tr')) : [];
        }
        function osInstallCardActive() {
            const card = cardOf('OS_INSTALLATION');
            return !!card && !card.hidden;
        }
        function priorityIdentity(row) {
            return row.querySelector('.vpType').value + '|' + row.querySelector('.vpTransport').value;
        }
        /**
         * 우선순위 진리표 — HDD 행의 NVMe 옵션 잠금 · (종류, 전송) 중복 행 강조 · 유효 조합 소진 시 추가 버튼 잠금 ·
         * 0 행 안내(OS 설치 카드가 있으면 저장 불가 문구). 서버 @AssertTrue 들과 같은 판정.
         */
        function applyPriorityConstraints() {
            if (!rcPriorityTbody) return;
            const rows = priorityRows();
            const seen = new Map();
            rows.forEach((row, i) => {
                row.querySelector('.vpRank').textContent = String(i + 1); // 순위 열 — 행 순서의 명시(CP6 검수)
                const typeSel = row.querySelector('.vpType');
                const transportSel = row.querySelector('.vpTransport');
                Array.from(transportSel.options).forEach(opt => {
                    setOptionState(opt, typeSel.value === 'HDD' && opt.value === 'NVME' ? MSG_HDD_NO_NVME : null);
                });
                const hddNvme = typeSel.value === 'HDD' && transportSel.value === 'NVME';
                const key = priorityIdentity(row);
                const dup = seen.has(key);
                if (!dup) seen.set(key, i + 1);
                transportSel.classList.toggle('has-error', hddNvme || dup);
                transportSel.title = hddNvme ? MSG_HDD_NO_NVME : dup ? MSG_PRIORITY_DUPLICATE + '(' + seen.get(key) + '번 행)' : '';
            });
            if (rcAddPriority) {
                const exhausted = seen.size >= PRIORITY_VALID_COMBOS && rows.length >= PRIORITY_VALID_COMBOS;
                rcAddPriority.disabled = exhausted;
                rcAddPriority.title = exhausted ? MSG_PRIORITY_EXHAUSTED : '';
            }
            if (rcPriorityHint) {
                const empty = rows.length === 0;
                const osFixed = diskGroupRows().some(row => row.querySelector('.dgRole').value === 'OS');
                rcPriorityHint.textContent = !empty ? '' : (osInstallCardActive() && !osFixed && diskGroupRows().length > 0)
                    ? HINT_PRIORITY_EMPTY_WITH_INSTALL : MSG_PRIORITY_EMPTY;
                rcPriorityHint.hidden = !empty;
            }
        }
        function addPriorityRow(data) {
            const row = cloneTemplateRow('tplPriorityRow');
            if (!row || !rcPriorityTbody) return;
            const d = data || {};
            if (d.diskType) row.querySelector('.vpType').value = d.diskType;
            if (d.transport) row.querySelector('.vpTransport').value = d.transport;
            if (d.capacityOrder) row.querySelector('.vpCapacityOrder').value = d.capacityOrder;
            ['.vpType', '.vpTransport', '.vpCapacityOrder']
                .forEach(sel => row.querySelector(sel).addEventListener('change', applyPriorityConstraints));
            bindRowDrag(row, rcPriorityTbody, applyPriorityConstraints);
            bindRowRemove(row);
            row.querySelector('[data-row-remove]').addEventListener('click', () => setTimeout(applyPriorityConstraints, 0));
            rcPriorityTbody.appendChild(row);
            applyPriorityConstraints();
        }
        function clearPriorityRows() {
            priorityRows().forEach(row => row.remove());
        }
        /** 기본 행으로 — 서버가 내린 defaultVolumePrioritiesJson(SSOT = VolumePriorityRuleRequest.defaults()) 그대로. */
        function resetPriorityRows() {
            clearPriorityRows();
            DEFAULT_VOLUME_PRIORITIES.forEach(row => addPriorityRow(row));
            applyPriorityConstraints();
        }
        function buildVolumePriorities() {
            return priorityRows().map(row => ({
                diskType: row.querySelector('.vpType').value,
                transport: row.querySelector('.vpTransport').value,
                capacityOrder: row.querySelector('.vpCapacityOrder').value
            }));
        }
        /** 중복 (종류, 전송) 행 → [{no, sameAsNo}] — precheck 용. */
        function duplicatePriorityRows() {
            const seen = new Map();
            const duplicates = [];
            priorityRows().forEach((row, i) => {
                const key = priorityIdentity(row);
                if (seen.has(key)) duplicates.push({no: i + 1, sameAsNo: seen.get(key)});
                else seen.set(key, i + 1);
            });
            return duplicates;
        }
        if (rcAddPriority) rcAddPriority.addEventListener('click', () => addPriorityRow());
        if (rcResetPriority) rcResetPriority.addEventListener('click', resetPriorityRows);

        const rcAddDiskGroup = document.getElementById('rcAddDiskGroup');
        if (rcAddDiskGroup) rcAddDiskGroup.addEventListener('click', () => addDiskGroupRow());
        if (rcRaidCard) rcRaidCard.addEventListener('change', applyDiskGroupConstraints);
        document.querySelectorAll('input[name="rcExistingPolicyRadio"]')
            .forEach(radio => radio.addEventListener('change', applyDestroyWarning));

        /* ---- root 비밀번호 (기존 유지 UX) ---- */

        function syncRootKeepState() {
            if (!oiRootKeep || !oiRootPassword) return;
            const keeping = !oiRootKeepWrap.hidden && oiRootKeep.checked;
            oiRootPassword.disabled = keeping;
            if (keeping) oiRootPassword.value = '';
            oiRootPassword.placeholder = keeping ? '기존 비밀번호 유지 중' : '비워 두면 root 계정 잠금';
        }

        /** 수정 pre-fill — 기존 root 비밀번호가 있음을 표시하고 유지 체크를 켠다. */
        function markRootHasExisting() {
            if (!oiRootKeepWrap) return;
            oiRootKeepWrap.hidden = false;
            oiRootKeep.checked = true;
            syncRootKeepState();
        }

        if (oiRootKeep) oiRootKeep.addEventListener('change', syncRootKeepState);

        /* ---- Administrator 비밀번호 (E4-1-a-2 · root 비밀번호와 같은 기존 유지 관용구) ---- */

        function syncWinAdminKeepState() {
            if (!oiWinAdminKeep || !oiWinAdminPassword) return;
            const keeping = !oiWinAdminKeepWrap.hidden && oiWinAdminKeep.checked;
            oiWinAdminPassword.disabled = keeping;
            if (keeping) oiWinAdminPassword.value = '';
            oiWinAdminPassword.placeholder = keeping ? '기존 비밀번호 유지 중' : '예: S3rver!2025';
        }

        /** 수정 pre-fill — 저장본에 비밀번호가 있음을 표시하고 유지 체크를 켠다(값은 서버가 이미 제거해 보낸다). */
        function markWinAdminHasExisting() {
            if (!oiWinAdminKeepWrap) return;
            oiWinAdminKeepWrap.hidden = false;
            oiWinAdminKeep.checked = true;
            syncWinAdminKeepState();
        }

        if (oiWinAdminKeep) oiWinAdminKeep.addEventListener('change', syncWinAdminKeepState);

        function buildWinAdminPassword() {
            const keeping = oiWinAdminKeepWrap && !oiWinAdminKeepWrap.hidden && oiWinAdminKeep.checked;
            if (keeping) return {password: null, keepExistingPassword: true};
            const value = oiWinAdminPassword ? oiWinAdminPassword.value : '';
            return {password: value || null, keepExistingPassword: false};
        }

        /* ---- 일반 사용자 행 ---- */

        function addUserRow(data, hasExistingPassword) {
            const row = cloneTemplateRow('tplUserRow');
            if (!row || !oiUserTbody) return;
            const d = data || {};
            row.querySelector('.uUsername').value = d.username || '';
            row.querySelector('.uSudoer').checked = !!d.isSudoer;

            const keepWrap = row.querySelector('.uKeepWrap');
            const keepChk = row.querySelector('.uKeep');
            const pwInput = row.querySelector('.uPassword');

            function syncKeep() {
                const keeping = !keepWrap.hidden && keepChk.checked;
                pwInput.disabled = keeping;
                if (keeping) pwInput.value = '';
                pwInput.placeholder = keeping ? '기존 비밀번호 유지 중' : '비밀번호';
            }

            if (hasExistingPassword) {
                // 저장본의 값은 같은 이름의 사용자에게만 이어진다(서버 retainFrom). 이름을 바꾸면 유지 칸을 거두고 비밀번호 칸을 연다.
                const usernameInput = row.querySelector('.uUsername');
                const savedName = usernameInput.value.trim();
                keepWrap.hidden = false;
                usernameInput.addEventListener('input', () => {
                    keepWrap.hidden = usernameInput.value.trim() !== savedName;
                    syncKeep();
                });
            }
            keepChk.addEventListener('change', syncKeep);
            syncKeep();
            bindRowRemove(row);
            const removeBtn = row.querySelector('[data-row-remove]');
            if (removeBtn) removeBtn.addEventListener('click', syncFirstUserSudo);   // 지운 뒤 새 첫 줄을 잠근다
            oiUserTbody.appendChild(row);
            syncFirstUserSudo();
        }

        /**
         * HF54 — 첫 사용자가 늘 sudo 를 받는 계열(Ubuntu)이면 표의 첫 줄 sudo 칸을 켠 채 잠그고, 다른 줄은 연다. 계열 표지는 서버의
         * OSFamily.isFirstUserSudoFixed 와 같은 값이고 저장 검사(LinuxAccountRules)가 같은 규칙으로 막는다. 사유는 구획 안내 줄에 한 번 있다.
         */
        function syncFirstUserSudo() {
            if (!oiUserTbody || !oiUserGroup) return;
            const fixed = (oiUserGroup.dataset.firstUserSudoFamilies || '').split(',').includes(installOsFamily());
            Array.from(oiUserTbody.querySelectorAll('tr')).forEach((row, i) => {
                const sudo = row.querySelector('.uSudoer');
                const lock = fixed && i === 0;
                if (lock) sudo.checked = true;
                sudo.disabled = lock;
            });
        }

        const oiAddUser = document.getElementById('oiAddUser');
        if (oiAddUser && oiUserTbody) oiAddUser.addEventListener('click', () => addUserRow());

        /* ─────────────────────────── OS_SETTING (E4-1-b-7) ─────────────────────────── */

        // OS 는 OS 설치 카드의 값을 따른다. 쓸 수 있는 계열 · 문구 · 스크립트 상한은 카드의 data-* 가 서버 값으로 내려 준다
        // (저장 가드 SettingSaveRequest.isOsSettingSupported · OsSettingScriptRequest 와 같은 SSOT). JS 는 계열 이름을 분기하지 않는다.
        const osCard = cardOf('OS_SETTING');
        const osGuide = document.getElementById('osGuide');
        const osDetailFields = document.getElementById('osDetailFields');
        const osServicesTbody = document.querySelector('#osServicesTable tbody');
        const osScriptTbody = document.getElementById('osScriptTbody');
        const osScriptError = document.getElementById('osScriptError');
        const osScriptFile = document.getElementById('osScriptFile');
        const osAddScript = document.getElementById('osAddScript');
        const osAddScriptWrap = document.getElementById('osAddScriptWrap');
        const stepAddBlockedHint = document.getElementById('stepAddBlockedHint');
        const osScripts = [];

        function osCardData(key) {
            return osCard ? (osCard.dataset[key] || '') : '';
        }

        /** OS 설치에서 고른 OS 의 계열이 카드 data-* 의 계열 목록(서버 OSFamily 판정)에 드는가. 고르지 않았으면 null. */
        function installOsFamilyIn(key) {
            const family = installOsFamily();
            return family === '' ? null : osCardData(key).split(',').includes(family);
        }

        /** SELinux 칸은 그 모드를 정하는 계열만 보인다(E4-1-c-6, 서버 OSFamily.isSelinuxManaged). */
        function selinuxManaged() {
            return installOsFamilyIn('selinuxFamilies') === true;
        }

        function syncSelinuxField() {
            const select = document.getElementById('osSelinuxMode');
            if (select) select.closest('.n-form-group').hidden = !selinuxManaged();
        }

        /** OS 설치에서 고른 OS 의 계열이 OS 설정을 쓸 수 있는가. 고르지 않았으면 null. */
        function osSettingSupported() {
            return installOsFamilyIn('osSettingFamilies');
        }

        /** 카드 안내 · 입력 영역 · [+ OS 설정] 버튼을 OS 설치 선택에 맞춘다. 사유 문구는 서버 문장이다. */
        function syncOsSelectionLock() {
            if (!osCard) return;
            const supported = osSettingSupported();
            const guide = supported === null ? osCardData('osSettingNeedOs')
                : supported ? '' : osCardData('osSettingUnsupported');
            if (osGuide) {
                osGuide.textContent = guide;
                osGuide.hidden = !guide;
            }
            if (osDetailFields) osDetailFields.hidden = supported !== true;
            syncSelinuxField();
            const addBtn = addButtonOf('OS_SETTING');
            const blocked = supported === false && osCard.hidden;
            if (addBtn) addBtn.disabled = blocked || !osCard.hidden;
            if (stepAddBlockedHint) {
                stepAddBlockedHint.textContent = blocked ? osCardData('osSettingUnsupported') : '';
                stepAddBlockedHint.hidden = !blocked;
            }
        }

        if (oiOsSelect) oiOsSelect.addEventListener('change', syncOsSelectionLock);

        function addServiceRow(data) {
            const row = cloneTemplateRow('tplServiceRow');
            if (!row || !osServicesTbody) return;
            const d = data || {};
            row.querySelector('.svcName').value = d.name || '';
            row.querySelector('.svcAction').value = d.action === 'DISABLE' ? 'DISABLE' : 'ENABLE';
            bindRowRemove(row);
            osServicesTbody.appendChild(row);
        }

        const osAddService = document.getElementById('osAddService');
        if (osAddService) osAddService.addEventListener('click', () => addServiceRow());

        function scriptSizeLabel(content) {
            const bytes = new TextEncoder().encode(content).length;
            return bytes < 1024 ? bytes + ' B' : (Math.round(bytes / 102.4) / 10) + ' KB';
        }

        /** 스크립트 목록을 다시 그리고 상한이면 [스크립트 추가] 를 잠근다(사유는 tooltip). */
        function renderScripts() {
            if (!osScriptTbody) return;
            osScriptTbody.replaceChildren();
            osScripts.forEach((script, i) => {
                const row = cloneTemplateRow('tplScriptRow');
                row.querySelector('.scNo').textContent = String(i + 1);
                row.querySelector('.scName').textContent = script.fileName;
                row.querySelector('.scSize').textContent = scriptSizeLabel(script.content);
                const up = row.querySelector('[data-script-up]');
                const down = row.querySelector('[data-script-down]');
                up.disabled = i === 0;
                down.disabled = i === osScripts.length - 1;
                up.addEventListener('click', () => moveScript(i, -1));
                down.addEventListener('click', () => moveScript(i, 1));
                row.querySelector('[data-script-remove]').addEventListener('click', () => {
                    osScripts.splice(i, 1);
                    renderScripts();
                });
                osScriptTbody.appendChild(row);
            });
            const full = osScripts.length >= Number(osCardData('scriptMaxCount') || 0);
            if (osAddScript) osAddScript.disabled = full;
            if (osAddScriptWrap) {
                osAddScriptWrap.setAttribute('data-tooltip-active', full ? 'true' : 'false');
                if (full) osAddScriptWrap.setAttribute('data-tooltip', osCardData('scriptLimit'));
                else osAddScriptWrap.removeAttribute('data-tooltip');
            }
        }

        function moveScript(index, delta) {
            const target = index + delta;
            if (target < 0 || target >= osScripts.length) return;
            const [moved] = osScripts.splice(index, 1);
            osScripts.splice(target, 0, moved);
            renderScripts();
        }

        function showScriptError(message) {
            if (!osScriptError) return;
            osScriptError.textContent = message || '';
            osScriptError.hidden = !message;
        }

        /** 업로드 즉시 거절하는 규칙은 서버 검증(OsSettingScriptRequest)과 같다: 크기 상한, NUL, 빈 내용. */
        function scriptRejection(content) {
            if (new TextEncoder().encode(content).length > Number(osCardData('scriptMaxBytes') || 0)) return osCardData('scriptTooBig');
            if (content.indexOf('\u0000') >= 0) return osCardData('scriptNotText');
            if (!content.trim()) return osCardData('scriptEmpty');
            return null;
        }

        if (osAddScript && osScriptFile) {
            osAddScript.addEventListener('click', () => osScriptFile.click());
            osScriptFile.addEventListener('change', () => {
                const file = osScriptFile.files && osScriptFile.files[0];
                osScriptFile.value = '';
                if (!file) return;
                const reader = new FileReader();
                reader.onload = () => {
                    const content = String(reader.result).split('\r\n').join('\n');
                    const rejection = scriptRejection(content);
                    showScriptError(rejection);
                    if (rejection) return;
                    osScripts.push({fileName: file.name, content: content});
                    renderScripts();
                };
                reader.readAsText(file, 'UTF-8');
            });
        }

        /* ─────────────────────────── Deprecated 자원 선택 안내 ─────────────────────────── */

        // 서버 계약 : disabled(effective) 자원은 옵션에서 아예 배제되므로 프론트는 deprecated 만 다룬다.
        // deprecated 는 저장을 막지 않는다 — modal 은 확인용이고, '그래도 적용' 외의 모든 종료는 이전 값으로 복원한다.
        // 옵션 메타(data-deprecated / data-deprecated-at)는 Thymeleaf 가 렌더한다.

        /** select 의 현재 선택이 deprecated 자원이면 소속 .n-form-group 라벨 옆에 '지원 중단' 뱃지 upsert, 아니면 제거. */
        function refreshDeprecatedBadge(selectEl) {
            if (!selectEl) return;
            const group = selectEl.closest('.n-form-group');
            const label = group ? group.querySelector('label.n-label') : null;
            if (!label) return;
            const opt = selectedOption(selectEl);
            const deprecated = !!opt && opt.dataset.deprecated === 'true';
            let badge = group.querySelector('[data-deprecated-badge]');
            if (deprecated && !badge) {
                badge = document.createElement('span');
                badge.className = 'n-badge n-badge-yellow'; // 자원 도메인의 Deprecated 뱃지 색과 통일
                badge.setAttribute('data-deprecated-badge', '');
                badge.textContent = '사용 중단';
                label.insertAdjacentElement('afterend', badge);
            } else if (!deprecated && badge) {
                badge.remove();
            }
        }

        /**
         * 뱃지 + '취소' 복원 기준값(data-deprecated-prev)을 현재 선택으로 동기화한다.
         * change 이벤트 없이 값이 바뀌는 프로그램적 경로(pre-fill / 보드 변경에 따른 펌웨어 LATEST 리셋)
         * 뒤에 호출해 기준값 드리프트를 막는다 — 이 경로에서는 modal 을 띄우지 않는다(뱃지만).
         */
        function commitDeprecatedSelection(selectEl) {
            if (!selectEl) return;
            selectEl.dataset.deprecatedPrev = selectEl.value;
            refreshDeprecatedBadge(selectEl);
        }

        /** modal 본문에 주입할 자원 정보 표 — 기존 n-detail-table 시각 계약 재사용 (인라인 style 0). */
        function buildDeprecatedInfoTable(resourceTypeLabel, info) {
            const table = document.createElement('table');
            table.className = 'n-detail-table';
            const tbody = document.createElement('tbody');
            [
                ['유형', resourceTypeLabel],
                ['이름', info.name || '-'],
                ['사용 중단 권고 일시', info.deprecatedAt || '-'],
                ['설명', info.description || '-']
            ].forEach(pair => {
                const tr = document.createElement('tr');
                const th = document.createElement('th');
                th.textContent = pair[0];
                const td = document.createElement('td');
                td.textContent = pair[1];
                tr.append(th, td);
                tbody.appendChild(tr);
            });
            table.appendChild(tbody);
            return table;
        }

        /** 옵션의 정보 표 재료(이름 · 사용 중단 권고 일시 · 설명). */
        function optionInfo(opt) {
            return {name: (opt.textContent || '').trim(), deprecatedAt: opt.dataset.deprecatedAt, description: opt.dataset.description};
        }

        /**
         * 사용 중단 권고 자원을 고를 때의 확인 창 — 셀렉트(BIOS · BMC · 메인보드 · RAID 카드)와 ISO 라디오가 같은 창 · 같은 정보 표 ·
         * 같은 복원 규칙을 쓰도록 한 곳에 둔다(E4-1-b-2 사용자 지시: 경험 동일). '그래도 적용' 외의 모든 종료(취소 · 바깥 · Esc)는 onCancel.
         */
        function confirmDeprecatedUse(resourceTypeLabel, info, onConfirm, onCancel) {
            if (!window.ConfirmModal) {
                // modal 자산 미로드 방어 — native confirm 금지라 fallback 없이 그대로 적용
                onConfirm();
                return;
            }
            let confirmed = false;
            window.ConfirmModal.open('deprecatedUse', {
                title: '사용 중단 권고 자원',
                message: '사용 중단이 권고된 자원입니다. 계속 사용하시겠습니까?',
                confirmLabel: '그래도 적용',
                confirmClass: 'n-btn-outline-warning',
                afterOpen: function (ctx) {
                    const messageEl = ctx.modal.querySelector('.cm-message');
                    const table = buildDeprecatedInfoTable(resourceTypeLabel, info);
                    if (messageEl) messageEl.insertAdjacentElement('afterend', table);
                    // cleanup — base 가 close 모든 경로(확인/취소/backdrop/Escape)에서 호출한다.
                    return function () {
                        table.remove();
                        if (!confirmed) onCancel();
                    };
                },
                beforeConfirm: function () {
                    confirmed = true; // close(→cleanup) 이 onConfirm 보다 먼저 실행되므로 여기서 마킹
                },
                onConfirm: onConfirm
            });
        }

        /**
         * deprecated 옵션 선택 시 확인 modal 을 띄우는 감시를 등록한다.
         *
         * 반드시 신규 change listener 로만 훅한다 — pre-fill 은 .value 대입 + 핸들러 직접 호출로 동작해
         * change 이벤트가 발생하지 않으므로, 기존 핸들러(onBoardModelChange 등) 내부에 modal 을 넣으면
         * 직접 호출 경로(pre-fill)에서도 떠버린다. 별도 listener 는 사용자 조작에서만 발화한다.
         *
         * @param selectEl          감시할 select
         * @param resourceTypeLabel modal 정보 표의 '유형' 표기
         * @param onRevert          복원 직후 재실행할 파생 핸들러 (보드/OS select 전용, 없으면 null)
         */
        function watchDeprecatedSelect(selectEl, resourceTypeLabel, onRevert) {
            if (!selectEl) return;
            commitDeprecatedSelection(selectEl); // 초기 선택을 복원 기준값으로
            selectEl.addEventListener('change', function () {
                const opt = selectedOption(selectEl);
                if (!opt || opt.dataset.deprecated !== 'true') {
                    commitDeprecatedSelection(selectEl);
                    return;
                }
                const prev = selectEl.dataset.deprecatedPrev || '';
                confirmDeprecatedUse(resourceTypeLabel, optionInfo(opt),
                    function () { commitDeprecatedSelection(selectEl); },
                    function () {
                        selectEl.value = prev;
                        if (onRevert) onRevert();
                        commitDeprecatedSelection(selectEl);
                    });
            });
        }

        /**
         * 사용 중단 권고 메인보드를 체크할 때의 확인 창(U10 — 셀렉트가 체크 칸이 됐다). 사용자 조작의 change 에서만 뜬다.
         * '그래도 적용' 외의 모든 종료는 체크를 되돌리고, 되돌림은 change 를 내지 않으므로 파생 정렬을 직접 부른다.
         */
        if (buBoardPanel) {
            buBoardPanel.addEventListener('change', function (e) {
                const chk = e.target;
                if (!chk || chk.type !== 'checkbox' || !chk.checked || chk.dataset.deprecated !== 'true') return;
                confirmDeprecatedUse('메인보드',
                    {name: chk.dataset.boardName, deprecatedAt: chk.dataset.deprecatedAt, description: chk.dataset.description},
                    function () {},
                    function () {
                        chk.checked = false;
                        onBoardModelChange();
                        commitDeprecatedSelection(buBios);
                        commitDeprecatedSelection(buBmc);
                        syncBsBoardLock();
                    });
            });
        }

        // 적용 대상 select — 환경/패키지그룹 선택지는 lifecycle 비대상이라 제외.
        watchDeprecatedSelect(buBios, 'BIOS 펌웨어', null);
        watchDeprecatedSelect(buBmc, 'BMC 펌웨어', null);
        // 사용 중단 OS 선택을 되돌리면 change 없이 값이 바뀌므로 OS 설정 잠금도 함께 다시 본다(E4-1-b-7).
        watchDeprecatedSelect(oiOsSelect, 'OS', () => {
            onInstallOsChange();
            restoreIsoAfterOsRevert();
            syncOsSelectionLock();
        });
        watchDeprecatedSelect(rcRaidCard, 'RAID 카드', applyDiskGroupConstraints); // U4-1-1

        // 보드 변경 시 onBoardModelChange 가 BIOS/BMC 를 change 이벤트 없이 LATEST 로 리셋하므로
        // 두 select 의 뱃지·복원 기준값도 함께 정렬한다 (등록 순서상 onBoardModelChange 뒤에 실행됨).
        if (buBoardPanel) {
            buBoardPanel.addEventListener('change', function () {
                commitDeprecatedSelection(buBios);
                commitDeprecatedSelection(buBmc);
            });
        }

        /* ─────────────────────────── BASIC_SETTING : 템플릿 선택 규칙(U10 Q5) ─────────────────────────── */

        // 서버 안전망(BasicSettingReferenceInspector)과 같은 규칙의 UI 1차 차단 :
        //   고른 메인보드(펌웨어 업데이트 단계)의 템플릿만 고를 수 있다. 보드마다 1 개 이상 골라야 저장된다(제출 전 검사).
        //   같은 보드의 템플릿끼리 선언 펌웨어(data-firmware-ids)가 겹치면 겹치는 쪽을 잠근다. 펌웨어 하나에 템플릿 하나다.
        const bsTemplatePanel = document.getElementById('bsTemplatePanel');
        const bsPrefillWarning = document.getElementById('bsPrefillWarning');

        // 펌웨어 업데이트 단계 없이 저장됐던 옛 정의서의 BIOS 설정 보드 선택. 그 단계를 넣을 때 이어받는다(adoptBsBoardIntoFirmwareStep).
        let savedBsBoardIds = [];

        /* U12: 템플릿마다 고른 템플릿 표의 줄이 있고, 고른 줄만 보인다. 고르기는 조회 창이 하고 폼은 줄을 보이고 숨긴다. */
        function bsTemplateRows() {
            return bsTemplatePanel ? Array.from(bsTemplatePanel.querySelectorAll('tr[data-template-row]')) : [];
        }

        function chosenTemplateRows() {
            return bsTemplateRows().filter(row => !row.hidden);
        }

        /** 고른 템플릿의 id 를 이은 글. 선택이 바뀌었는지 견주는 데 쓴다. */
        function chosenTemplateIds() {
            return chosenTemplateRows().map(row => row.dataset.templateId).join(',');
        }

        /** 고른 템플릿을 ids 로 바꾼다. 선택지에 없는 id 는 건너뛰고 그 수를 돌려준다(삭제 레이스). */
        function setChosenTemplates(ids) {
            const wanted = ids.map(String);
            const rows = bsTemplateRows();
            const before = chosenTemplateIds();
            rows.forEach(row => { row.hidden = !wanted.includes(row.dataset.templateId); });
            const empty = bsTemplatePanel ? bsTemplatePanel.querySelector('[data-template-empty]') : null;
            if (empty) empty.hidden = chosenTemplateRows().length > 0;
            // 고르기는 조회 창에서 하므로 폼의 입력 사건이 나지 않는다. 고른 것이 실제로 바뀌었을 때만 이 칸의 오류를 지운다(HF60).
            // 이 함수는 메인보드나 단계가 바뀔 때도 같은 선택으로 다시 불리므로, 바뀌지 않았으면 오류를 둔다.
            const errored = bsTemplatePanel ? bsTemplatePanel.closest('.has-error') : null;
            if (errored && window.FormError && before !== chosenTemplateIds()) window.FormError.clearField(errored);
            return wanted.filter(id => !rows.some(row => row.dataset.templateId === id)).length;
        }

        function firmwareIdsOf(row) {
            return (row.dataset.firmwareIds || '').split(',').filter(id => id !== '');
        }

        /** 템플릿 규칙이 기준으로 삼는 보드. 펌웨어 업데이트 단계가 있으면 그 선택, 없으면(옛 정의서) 저장돼 있던 선택이다. */
        function bsBoardIds() {
            return stepOpen('BASIC_UPDATE') ? chosenBoardIds() : savedBsBoardIds.map(String);
        }

        /**
         * 펌웨어 업데이트 단계와 BIOS 설정의 보드를 맞춘다. BIOS 설정 카드는 따로 고를 칸이 없고 펌웨어 업데이트 단계의 선택을 따른다.
         * 서버 @AssertTrue(boardSelectionConsistent) 가 direct POST 안전망이다.
         */
        function syncBsBoardLock() {
            refreshBoardRequiredHint();
            // 펌웨어 업데이트 단계 없이 저장됐던 옛 정의서의 수정 화면. 폼은 둘을 함께 넣고 제거를 잠그므로 새로 만들 때는 생기지 않는다.
            const firmwareStepRequired = document.getElementById('bsFirmwareStepRequired');
            if (firmwareStepRequired) {
                firmwareStepRequired.hidden = !biosSettingLacksFirmwareStep();
                if (firmwareStepRequired.hidden) clearBareErrorMark(firmwareStepRequired);
            }
            refreshBiosEmptyHint();
            refreshBsTemplateRules();
        }

        /**
         * 사용자가 펌웨어 업데이트 단계를 BIOS 설정보다 나중에 넣을 때(BIOS 설정만 저장돼 있던 옛 정의서의 수정 화면),
         * BIOS 설정에 저장돼 있던 메인보드 선택을 새 단계가 이어받는다. 이어받지 않으면 새 단계가 보드 없이 시작해
         * 저장해 둔 보드의 뜻이 말없이 사라진다. 체크만 옮기고 change 이벤트는 내지 않는다(사용 중단 확인 창을 다시 띄울 일이 아니다).
         */
        function adoptBsBoardIntoFirmwareStep() {
            if (!stepOpen('BASIC_SETTING') || stepOpen(requiredStepOf('BASIC_SETTING'))) return;
            if (savedBsBoardIds.length === 0 || chosenBoardIds().length > 0) return;
            staleBoardIds = restoreSavedBoards(savedBsBoardIds);
            onBoardModelChange();
            [buBios, buBmc].forEach(commitDeprecatedSelection);
            // 사용자가 템플릿을 바꿨을 수 있다. 저장본이 아니라 지금 고른 템플릿에서 함께 빠질 것을 찾는다
            refreshStaleBoardHint(chosenTemplateRows().map(row => row.dataset.templateId));
            openInitialBoardView();
        }

        /** BIOS 설정이 요구하는 단계(서버 enum 이 내려 준 선행 단계)가 열려 있지 않은가. 저장 가드와 같은 조건이다. */
        function biosSettingLacksFirmwareStep() {
            const required = requiredStepOf('BASIC_SETTING');
            return stepOpen('BASIC_SETTING') && !!required && !stepOpen(required);
        }

        /** 고른 보드 가운데 템플릿을 하나도 고르지 않은 보드(id). 제출 전 검사가 저장을 막는다. */
        function boardsMissingTemplate() {
            const chosen = chosenTemplateRows();
            return bsBoardIds().filter(boardId => !chosen.some(row => row.dataset.boardModelId === boardId));
        }

        /**
         * 메인보드마다 구울 BIOS 펌웨어를 선언한 템플릿이 있는지 알린다. 저장은 막지 않는다. 막는 것은 할당과 개시다.
         * 굽기 목표(data-flash-target), 템플릿의 펌웨어 목록(data-firmware-ids), 문장의 틀은 서버가 내려 주고 여기서는 목록에 들어 있는지만 본다.
         * 템플릿이 하나인 보드는 그 템플릿을, 여럿인 보드는 메인보드를 짚는다(BiosTemplateFirmwarePolicy.noneDeclaredReason 과 같다).
         * 보드 하나에 버전을 지정한 정의서는 줄마다 사유가 붙고 제출 전 검사가 막으므로 여기서 되풀이하지 않는다(U12).
         */
        function refreshBsFirmwareNotice() {
            const notice = document.getElementById('bsFirmwareNotice');
            if (!notice) return;
            const lines = [];
            if (stepOpen('BASIC_SETTING') && stepOpen('BASIC_UPDATE') && pinnedBios() === null) {
                const chosen = chosenTemplateRows();
                bsBoardIds().forEach(boardId => {
                    const own = chosen.filter(row => row.dataset.boardModelId === boardId);
                    if (own.length === 0) return; // 템플릿이 빠진 보드는 제출 전 검사가 막는다
                    const target = biosTargetOf(boardId);
                    if (!target) {
                        // 보드가 하나인 정의서의 '승인된 펌웨어 없음' 은 펌웨어 업데이트 카드의 안내가 말한다.
                        if (singleBoardId() === null) {
                            lines.push(notice.dataset.boardBiosNonePattern.split('{0}').join(boardNameOf(boardId)));
                        }
                        return;
                    }
                    if (own.some(row => firmwareIdsOf(row).includes(target.id))) return;
                    lines.push(own.length === 1
                        ? notice.dataset.notDeclaredPattern.split('{1}').join(target.version).split('{0}').join(own[0].dataset.templateName)
                        : notice.dataset.noneDeclaredPattern.split('{1}').join(target.version).split('{0}').join(boardNameOf(boardId)));
                });
            }
            notice.replaceChildren(...lines.map(text => {
                const line = document.createElement('div');
                line.textContent = text;
                return line;
            }));
            notice.hidden = lines.length === 0;
        }

        /** 보드 하나에 BIOS 버전을 지정했으면 {id, version}, 아니면 null(BasicUpdateRequest.pinnedBiosFirmwareId 와 같은 조건). */
        function pinnedBios() {
            if (!buBios || !stepOpen('BASIC_UPDATE') || singleBoardId() === null || buBios.value === FIRMWARE_LATEST) return null;
            const option = selectedOption(buBios);
            return option && option.value ? {id: option.value, version: option.textContent.trim()} : null;
        }

        /** 지정 버전을 선언하지 않은 고른 템플릿의 사유. 서버 BiosTemplateFirmwarePolicy.pinnedBlockReason 과 같은 판정과 문장이다. */
        function pinnedReasonOf(row, pinned) {
            if (!pinned || firmwareIdsOf(row).includes(pinned.id)) return null;
            return (bsTemplatePanel.dataset.pinnedPattern || '').split('{0}').join(pinned.version);
        }

        /** 고른 템플릿 가운데 지정 버전을 선언하지 않은 것. 제출 전 검사가 막는다. */
        function pinnedViolations() {
            const pinned = pinnedBios();
            return chosenTemplateRows()
                .map(row => ({row: row, reason: pinnedReasonOf(row, pinned)}))
                .filter(item => item.reason !== null);
        }

        /**
         * 선택 규칙 재평가. 훅 : 보드 체크 change / 단계 추가·제거 / BIOS 버전 change / 조회 창 적용 / pre-fill 말미.
         * 고른 보드 밖이 된 템플릿은 지금처럼 뺀다. 지정 버전을 선언하지 않게 된 템플릿은 빼지 않고 사유를 보인다(U12 D5).
         */
        function refreshBsTemplateRules() {
            const rows = bsTemplateRows();
            if (rows.length === 0) {
                refreshBsFirmwareNotice();
                return;
            }
            const boards = bsBoardIds();
            // 보드를 아직 하나도 고르지 않았으면(새 폼, 옛 '자동 감지' 정의서의 수정 화면) 저장돼 있던 선택을 풀지 않는다.
            if (boards.length > 0) {
                setChosenTemplates(chosenTemplateRows()
                    .filter(row => boards.includes(row.dataset.boardModelId))
                    .map(row => row.dataset.templateId));
            }
            const pinned = pinnedBios();
            rows.forEach(row => {
                const reason = row.hidden ? null : pinnedReasonOf(row, pinned);
                const slot = row.querySelector('[data-pinned-reason]');
                if (slot) {
                    slot.textContent = reason || '';
                    slot.hidden = reason === null;
                }
            });
            const opener = document.getElementById('bsTemplatePickerOpen');
            if (opener) opener.disabled = boards.length === 0;
            refreshBsFirmwareNotice();
        }

        /* ─────────────────────────── BASIC_SETTING : 템플릿 조회 창(U12) ─────────────────────────── */

        // 창의 줄은 서버가 그린다(지정 판정과 사유, 굽기 목표 배지). 같은 보드에서 선언이 겹치는 줄은 고른 것에 따라 바뀌어 여기서 흐린다.
        const templatePicker = document.getElementById('biosTemplatePicker');
        const templatePickerBody = document.getElementById('biosTemplatePickerBody');
        const templatePickerApply = document.getElementById('biosTemplatePickerApply');
        let templatePickerSearch = null;
        let templatePickerMulti = null;

        function templatePickerUrl() {
            const query = new URLSearchParams();
            bsBoardIds().forEach(id => query.append('boardIds', id));
            const pinned = pinnedBios();
            if (pinned) query.set('pinnedFirmwareId', pinned.id);
            return templatePicker.dataset.fetchUrl + '?' + query.toString();
        }

        function overlapText(other) {
            return "템플릿 '" + other.dataset.templateName + "' 와 같은 BIOS 펌웨어를 기준이나 호환으로 두고 있습니다.";
        }

        /** 고른 줄과 같은 보드에서 선언이 겹치는 줄. 없으면 null. */
        function overlapWith(row, chosen) {
            const ids = firmwareIdsOf(row);
            return chosen.find(other => other.dataset.pickerId !== row.dataset.pickerId
                && other.dataset.boardModelId === row.dataset.boardModelId
                && firmwareIdsOf(other).some(id => ids.includes(id))) || null;
        }

        /**
         * 겹침 잠금. 위 묶음의 줄끼리 겹치면(머리 체크 칸으로 한꺼번에 골랐을 때) 뒤의 것을 내린다. 체크는 위에서부터 남긴다.
         * 아래 묶음의 줄은 고른 줄과 겹치면 흐리고 사유를 단다. 서버가 막은 줄(data-server-selectable 없음)은 건드리지 않는다.
         */
        function applyTemplateOverlapLocks() {
            const area = templatePickerBody.querySelector('[data-template-picker]');
            if (!area || !templatePickerMulti) return;
            const chosen = Array.from(area.querySelectorAll('[data-picker-chosen] tr[data-picker-id]'));
            const clash = chosen.find((row, index) => overlapWith(row, chosen.slice(0, index)) !== null);
            if (clash) {
                clash.querySelector('[data-picker-check]').click(); // 내리면 onChange 로 다시 들어온다
                return;
            }
            area.querySelectorAll('[data-picker-results] tr[data-picker-id][data-server-selectable]').forEach(row => {
                const other = overlapWith(row, chosen);
                const check = row.querySelector('[data-picker-check]');
                const reason = row.querySelector('[data-overlap-reason]');
                if (other) row.removeAttribute('data-picker-selectable');
                else row.setAttribute('data-picker-selectable', 'true');
                row.classList.toggle('n-lookup-row-disabled', !!other);
                if (check) check.disabled = !!other;
                if (reason) {
                    reason.textContent = other ? overlapText(other) : '';
                    reason.hidden = !other;
                }
            });
            templatePickerMulti.render();
        }

        function closeTemplatePicker() {
            if (templatePickerSearch) templatePickerSearch.cancel();
            templatePicker.hidden = true;
            templatePickerMulti = null;
            const opener = document.getElementById('bsTemplatePickerOpen');
            if (opener) opener.focus({preventScroll: true});
        }

        async function openTemplatePicker() {
            templatePickerApply.disabled = true;
            templatePickerMulti = null;
            templatePicker.hidden = false;
            await templatePickerSearch.open(templatePickerUrl());
            const area = templatePickerBody.querySelector('[data-template-picker]');
            if (!area || templatePicker.hidden) return;
            templatePickerMulti = window.PickerMulti.attach(area, {
                initialIds: chosenTemplateRows().map(row => row.dataset.templateId),
                onChange: applyTemplateOverlapLocks
            });
            applyTemplateOverlapLocks();
            templatePickerApply.disabled = false;
            const q = area.querySelector('[data-picker-q]');
            if (q) q.focus({preventScroll: true});
        }

        if (templatePicker && templatePickerBody && window.PickerSearch && window.PickerMulti) {
            templatePickerSearch = window.PickerSearch.attach(templatePickerBody, {
                onResults: function () {
                    if (!templatePickerMulti) return;
                    templatePickerMulti.sync();
                    applyTemplateOverlapLocks();
                }
            });
            const opener = document.getElementById('bsTemplatePickerOpen');
            if (opener) opener.addEventListener('click', openTemplatePicker);
            templatePicker.querySelectorAll('[data-picker-close]').forEach(button =>
                button.addEventListener('click', closeTemplatePicker));
            templatePicker.addEventListener('keydown', e => {
                if (e.key === 'Escape' && !e.target.closest('[data-picker-filter]')) closeTemplatePicker();
            });
            templatePickerApply.addEventListener('click', () => {
                if (!templatePickerMulti) return;
                setChosenTemplates(templatePickerMulti.chosenIds());
                closeTemplatePicker();
                refreshBsTemplateRules();
            });
        }

        if (bsTemplatePanel) {
            // 보드 체크 변경 재평가 — 기존 listener(펌웨어 정렬/deprecated 뱃지) 뒤에 등록해 최종 값 기준으로 실행
            if (buBoardPanel) buBoardPanel.addEventListener('change', syncBsBoardLock);
            setChosenTemplates([]);
            refreshBsTemplateRules(); // 초기 정렬 (생성 폼 기본 상태)
        }

        /* ─────────────────────────── 페이로드 조립 ─────────────────────────── */

        // E4-1-b-2 D-18 — 비밀번호는 항상 평문으로 보내고 서버가 저장 때 해시한다(암호화 여부 체크 없음).
        function buildRootPassword() {
            const keeping = oiRootKeepWrap && !oiRootKeepWrap.hidden && oiRootKeep.checked;
            if (keeping) return {password: null, keepExistingPassword: true};
            const value = oiRootPassword.value;
            if (!value) return null; // root 잠금 설치
            return {password: value, keepExistingPassword: false};
        }

        function buildPartitions() {
            return Array.from(oiPartitionTbody.querySelectorAll('tr')).map(row => ({
                mountPoint: row.querySelector('.pMountPoint').value.trim(),
                fileSystem: row.querySelector('.pFileSystem').value,
                size: intOrNull(row.querySelector('.pSize').value) || 0,
                sizeUnit: row.querySelector('.pSizeUnit').value,
                isGrow: row.querySelector('.pGrow').checked
            }));
        }

        function buildUsers() {
            return Array.from(oiUserTbody.querySelectorAll('tr')).map(row => {
                const keepWrap = row.querySelector('.uKeepWrap');
                const keeping = keepWrap && !keepWrap.hidden && row.querySelector('.uKeep').checked;
                return {
                    username: row.querySelector('.uUsername').value.trim(),
                    password: keeping ? null : (row.querySelector('.uPassword').value || null),
                    isSudoer: row.querySelector('.uSudoer').checked,
                    keepExistingPassword: !!keeping
                };
            });
        }

        // 단계 타입별 페이로드 빌더 — switch 사다리 대신 type 키 맵으로 확장한다.
        // 계열 판별자 리터럴(RHEL_BASED/DEBIAN_BASED)은 OSFamily 상수명과 일치해야 한다
        // (선택지 option 의 data-os-family 도 서버가 같은 상수명으로 렌더).
        /** 펌웨어 select 값 → FirmwareSelectionRequest ({mode, firmwareId}). LATEST 는 id 없음. */
        function buildFirmwareSelector(select) {
            const value = select.value;
            return value === FIRMWARE_LATEST
                ? {mode: 'LATEST', firmwareId: null}
                : {mode: 'SPECIFIED', firmwareId: intOrNull(value)};
        }

        const stepBuilders = {
            BASIC_UPDATE: function () {
                return {
                    type: 'BASIC_UPDATE',
                    boardModel: {mode: 'SPECIFIED', boardModelIds: chosenBoardIds().map(intOrNull)},
                    bios: buildFirmwareSelector(buBios),
                    bmc: buildFirmwareSelector(buBmc)
                };
            },
            BASIC_SETTING: function () {
                return {
                    type: 'BASIC_SETTING',
                    boardModel: {mode: 'SPECIFIED', boardModelIds: bsBoardIds().map(intOrNull)},
                    biosSettingTemplateIds: chosenTemplateRows()
                        .map(row => intOrNull(row.dataset.templateId))
                        .filter(id => id != null)
                };
            },
            RAID_CONFIGURATION: function () {
                return {
                    type: 'RAID_CONFIGURATION',
                    raidCardId: rcRaidCard ? intOrNull(rcRaidCard.value) : null,   // 소프트참조(null = 전제 없음)
                    diskGroups: buildDiskGroups(),
                    volumePriorities: buildVolumePriorities(),                       // U4-1-2 — 빈 배열도 명시적 값(열거 순서)
                    existingConfigPolicy: selectedExistingPolicy()                   // E3.5-4 D-7 — 미선택 null(구 저장본 호환)
                };
            },
            OS_INSTALLATION: function () {
                // E4-1-a-2 — 판별자 = 선택 OS 의 계열(data-os-family). Windows 만 설치 이미지 · Administrator 비밀번호를 싣는다.
                const family = installOsFamily();
                const payload = {
                    type: 'OS_INSTALLATION',
                    osFamily: family || null,
                    osMetadataId: intOrNull(oiOsSelect.value),
                    isoId: intOrNull(chosenIsoId())
                };
                if (family === 'WINDOWS') {
                    payload.imageName = oiWindowsImage && oiWindowsImage.value ? oiWindowsImage.value : null;
                    payload.administratorPassword = buildWinAdminPassword();
                }
                if (family === 'RHEL_BASED' || family === 'DEBIAN_BASED') {
                    // E4-1-b-2 — 리눅스 공통(시간대 · 파티션 · 사용자)
                    payload.timezone = {timezone: tzValue(), isUTC: document.getElementById('oiIsUtc').checked};
                    payload.partitions = buildPartitions();
                    payload.users = buildUsers();
                }
                if (family === 'RHEL_BASED') {
                    payload.rootPassword = buildRootPassword();
                    const envOpt = chosenEnvironmentOption();
                    payload.environmentId = envOpt ? intOrNull(envOpt.querySelector('input[type="radio"]').value) : null;
                    payload.packageGroupIds = Array.from(form.querySelectorAll('.n-pkg-group:not(.unavailable) input[type="checkbox"]:checked'))
                        .map(chk => intOrNull(chk.value)).filter(v => v != null);
                    payload.isKDumpEnabled = document.getElementById('oiKdump').checked;
                    if (oiAllowSshBox && !oiAllowSshBox.hidden) payload.allowSshRoot = document.getElementById('oiAllowSshRoot').checked;
                }
                if (family === 'DEBIAN_BASED') {
                    // HF33 — Ubuntu 고유값(호스트명은 필수 · 형식 검증은 서버 @Valid)
                    payload.hostname = document.getElementById('oiHostname').value.trim();
                    payload.installSshServer = oiInstallSsh.checked;
                    payload.allowSshPassword = oiAllowSshPassword.checked;
                }
                return payload;
            },
            OS_SETTING: function () {
                // OS 는 OS 설치 카드의 값을 따른다(선행 단계 · E4-1-b-7). 같은 OS 검사(isOsSelectionConsistent)는 서버 안전망.
                const opt = oiOsSelect && oiOsSelect.value ? selectedOption(oiOsSelect) : null;
                return {
                    type: 'OS_SETTING',
                    osFamily: opt ? (opt.dataset.osFamily || null) : null,
                    osMetadataId: intOrNull(oiOsSelect ? oiOsSelect.value : ''),
                    selinuxMode: selinuxManaged() ? document.getElementById('osSelinuxMode').value : undefined,
                    services: Array.from(osServicesTbody.querySelectorAll('tr')).map(row => ({
                        name: row.querySelector('.svcName').value.trim(),
                        action: row.querySelector('.svcAction').value
                    })).filter(svc => svc.name.length > 0),
                    additionalPackages: splitCsv(document.getElementById('osAdditionalPackages').value),
                    scripts: osScripts.map(script => ({fileName: script.fileName, content: script.content}))
                };
            }
        };

        function buildPayload() {
            const processList = [];
            const stepTypeByIndex = [];
            activeCards().forEach(card => {
                const type = card.dataset.processCard;
                const builder = stepBuilders[type];
                if (!builder) return;
                processList.push(builder());
                stepTypeByIndex.push(type);
            });
            return {
                payload: {name: document.getElementById('settingName').value, processList: processList},
                stepTypeByIndex: stepTypeByIndex
            };
        }

        /* ─────────────────────────── 에러 렌더링 ─────────────────────────── */

        /** form-validation.css 계약(.has-error / .field-error-message)으로 인라인 에러를 칠한다. */
        function paintFieldError(target, message) {
            target.classList.add('has-error');
            const group = target.closest('.n-form-group');
            const anchor = group || target.parentElement || target;
            // HF9 — 같은 앵커(카드 본문 폴백 등)에 여러 사유가 오면 누적한다. 렌더 시작의 FormError.clear 가 옛 메시지를
            // 지우므로 여기서 다시 지우면 뒤 사유가 앞 사유를 덮는다(HF12 CP5 F-1 — 3건 중 1건만 남았다). 같은 문장은 1회.
            const duplicate = Array.prototype.some.call(
                anchor.querySelectorAll(':scope > .field-error-message'), el => el.textContent === (message || ''));
            if (duplicate) return;
            const note = document.createElement('div');
            note.className = 'field-error-message';
            note.textContent = message || '';
            if (group) group.appendChild(note);
            else target.insertAdjacentElement('afterend', note);
            // 에러가 접힌 카드 안에 있으면 펼쳐서 보이게 한다.
            const card = target.closest('details[data-process-card]');
            if (card) card.open = true;
        }

        /**
         * 서버 fieldErrors 를 폼에 매핑한다.
         * "processList[i].local.path" 는 stepTypeByIndex 로 해당 단계 카드를 찾은 뒤
         * 카드 내부의 data-error-field 를 로컬 경로 → 상위 경로 순으로 축약하며 탐색한다
         * (예: partitions[0].mountPoint → partitions[0] → partitions,
         *      boardModel.modeConsistent → boardModel, bios.modeConsistent → bios.
         *      firmwareSelectionCoherent 는 BIOS/BMC 행 컨테이너에 exact-match).
         * 전역 FormError 는 문서 전체 exact-match 라 카드 스코프 중첩 경로에 맞지 않아
         * 본 폼 전용 매퍼를 두되, 시각 계약(.has-error)과 clear 는 FormError 를 재사용한다.
         */
        function resolveErrorTarget(field, stepTypeByIndex) {
            const m = /^processList\[(\d+)\]\.?(.*)$/.exec(field || '');
            if (!m) {
                return form.querySelector('[data-error-field="' + UiUtil.cssEscape(field || '') + '"]');
            }
            const type = stepTypeByIndex[parseInt(m[1], 10)];
            const card = type ? cardOf(type) : null;
            if (!card) return null;
            let local = m[2];
            while (local) {
                const target = card.querySelector('[data-error-field="' + UiUtil.cssEscape(local) + '"]');
                if (target) return target;
                const shorter = local.replace(/(\.[^.\[\]]+|\[\d+\])$/, '');
                if (shorter === local) break;
                local = shorter;
            }
            return card.querySelector('.n-accordion-body') || card;
        }

        function renderServerErrors(body, stepTypeByIndex) {
            if (window.FormError) window.FormError.clear(form);
            const data = body || {};
            const overflow = [];
            let mapped = 0;
            let firstTarget = null;
            (data.fieldErrors || []).forEach(fe => {
                if (!fe) return;
                const target = fe.field ? resolveErrorTarget(fe.field, stepTypeByIndex) : null;
                if (!target) {
                    overflow.push((fe.field ? fe.field + ': ' : '') + (fe.message || ''));
                    return;
                }
                paintFieldError(target, fe.message);
                if (!firstTarget) firstTarget = target;
                mapped++;
            });
            // 전부 인라인 매핑되면 요약 message 는 중복이므로 배너 생략 (FormError 와 동일 규칙)
            const bannerLines = (mapped > 0 && overflow.length === 0) ? [] : [data.message].concat(overflow);
            showBanner(bannerLines);
            if (firstTarget) firstTarget.scrollIntoView({behavior: 'smooth', block: 'center'});
            else if (banner && !banner.hidden) banner.scrollIntoView({behavior: 'smooth', block: 'center'});
        }

        /* ─────────────────────────── 제출 전 최소 정합 검사 ─────────────────────────── */

        /**
         * 서버가 의미 있는 필드 에러로 응답할 수 없는 구조 결함만 사전 차단한다 :
         *  - 단계 0개 (배너)
         *  - OS 단계의 판별자 누락 (osFamily 없이 전송하면 Jackson subtype 해석 실패 → 모호한 400)
         *  - grow 아닌 파티션의 크기 미입력
         *  - BASIC_SETTING 의 템플릿 미선택 (서버 @NotEmpty 400 의 1차 차단 — 즉시 피드백)
         * 그 외 검증은 제출 후 서버 400 fieldErrors 를 인라인 렌더한다.
         */
        function precheck(payload, stepTypeByIndex) {
            if (payload.processList.length === 0) {
                showBanner('최소 하나 이상의 프로비저닝 단계를 추가해야 합니다.');
                return false;
            }
            let ok = true;
            // U10 — 펌웨어 업데이트는 메인보드를 하나 이상, BIOS 설정은 고른 보드마다 템플릿을 하나 이상(서버 검증과 같은 문장).
            if (stepTypeByIndex.includes('BASIC_UPDATE') && chosenBoardIds().length === 0) {
                const container = cardOf('BASIC_UPDATE').querySelector('[data-error-field="boardModel"]');
                // 같은 문장이 안내와 오류로 두 번 서지 않게 안내를 숨기고 오류 한 줄로 보인다(OS 설정 안내와 같은 방식).
                const hint = document.getElementById('buBoardRequiredHint');
                if (hint) hint.hidden = true;
                if (container) paintFieldError(container, hint ? hint.textContent.trim() : '');
                ok = false;
            }
            const missingBoards = stepTypeByIndex.includes('BASIC_SETTING') ? boardsMissingTemplate() : [];
            if (missingBoards.length) {
                const container = cardOf('BASIC_SETTING').querySelector('[data-error-field="biosSettingTemplateIds"]');
                if (container) paintFieldError(container,
                    (bsTemplatePanel.dataset.missingPattern || '').split('{0}').join(missingBoards.map(boardNameOf).join(', ')));
                ok = false;
            }
            // U12: 보드 하나에 지정한 버전을 선언하지 않은 템플릿. 서버 400 과 같은 문장이다(InvalidBiosTemplateSelectionException.pinnedNotDeclared).
            const pinnedViolation = stepTypeByIndex.includes('BASIC_SETTING') ? pinnedViolations()[0] : null;
            if (pinnedViolation) {
                const container = cardOf('BASIC_SETTING').querySelector('[data-error-field="biosSettingTemplateIds"]');
                if (container) paintFieldError(container,
                    'BIOS 세팅 템플릿(' + pinnedViolation.row.dataset.templateName + '): ' + pinnedViolation.reason);
                ok = false;
            }
            payload.processList.forEach((proc, i) => {
                // OS · ISO 선택 누락은 줄(검색 선택기)의 오류 자리에 표시한다. 판별자는 고른 OS 의 계열이라 따로 보지 않는다.
                if ((proc.type === 'OS_INSTALLATION' || proc.type === 'OS_SETTING')
                    && proc.osMetadataId == null) {
                    const card = cardOf(stepTypeByIndex[i]);
                    const select = card ? card.querySelector('[data-error-field="osMetadataId"]') : null;
                    if (select) paintFieldError(select, 'OS 를 선택해야 합니다.');
                    ok = false;
                }
                // E4-1-b-7 — OS 설정을 쓸 수 없는 계열이면 막는다. 같은 문장이 회색 안내와 오류로 두 번 서지 않도록 안내를 숨기고
                // 오류 한 줄로 보인다(CP5 F-1). OS 설치 선택을 바꾸면 syncOsSelectionLock 이 안내를 다시 맞춘다.
                if (proc.type === 'OS_SETTING' && proc.osMetadataId != null && osSettingSupported() === false) {
                    if (osGuide) {
                        osGuide.hidden = true;
                        paintFieldError(osGuide, osCardData('osSettingUnsupported'));
                    }
                    ok = false;
                }
                if (proc.type === 'OS_INSTALLATION' && proc.osMetadataId != null && proc.isoId == null) {
                    const card = cardOf(stepTypeByIndex[i]);
                    const select = card ? card.querySelector('[data-error-field="isoId"]') : null;
                    if (select) paintFieldError(select, '설치 ISO 를 선택해야 합니다.');
                    ok = false;
                }
                // HF54 — 리눅스 사용자 비밀번호 필수의 1차 차단. 서버 400(InvalidUserAccessException.passwordRequired)과 같은 문장이다.
                // 이름이 빈 줄은 서버의 이름 필수 검증이 먼저 말하므로 여기서 보지 않는다.
                if (proc.type === 'OS_INSTALLATION' && Array.isArray(proc.users) && oiUserGroup) {
                    const missing = proc.users.find(u => u.username && !u.keepExistingPassword && !u.password);
                    if (missing) {
                        paintFieldError(oiUserGroup,
                            (oiUserGroup.dataset.passwordRequiredPattern || '').split('{0}').join(missing.username));
                        ok = false;
                    }
                }
                // E4-1-a-2 — Windows 필수 둘(설치 이미지 · Administrator 비밀번호)의 1차 차단. 서버 Layer A 와 같은 문장.
                if (proc.type === 'OS_INSTALLATION' && proc.osFamily === 'WINDOWS') {
                    const card = cardOf(stepTypeByIndex[i]);
                    if (proc.imageName == null) {
                        const select = card ? card.querySelector('[data-error-field="imageName"]') : null;
                        if (select) paintFieldError(select, '설치 이미지를 선택해야 합니다.');
                        ok = false;
                    }
                    const pw = proc.administratorPassword;
                    if (!pw || (!pw.keepExistingPassword && !pw.password)) {
                        const group = card ? card.querySelector('[data-error-field="administratorPassword"]') : null;
                        if (group) paintFieldError(group, 'Administrator 비밀번호를 입력해야 합니다.');
                        ok = false;
                    }
                }
                if (proc.type === 'BASIC_SETTING'
                    && (!proc.biosSettingTemplateIds || proc.biosSettingTemplateIds.length === 0)) {
                    const card = cardOf('BASIC_SETTING');
                    const panel = card ? card.querySelector('[data-error-field="biosSettingTemplateIds"]') : null;
                    if (panel) paintFieldError(panel, 'BIOS 세팅 템플릿을 1개 이상 선택해야 합니다.');
                    ok = false;
                }
            });
            // BIOS 설정은 펌웨어 업데이트와 함께만 저장된다(SettingSaveRequest.isBiosSettingWithFirmwareUpdate 의 1차 차단).
            // 카드의 안내 줄(bsFirmwareStepRequired)이 이미 같은 문장을 보이므로 문장을 덧붙이지 않고 강조만 한다.
            if (biosSettingLacksFirmwareStep()) {
                const container = form.querySelector('[data-error-field="biosSettingWithFirmwareUpdate"]');
                if (container) {
                    container.hidden = false;
                    container.classList.add('has-error');
                    const card = container.closest('details[data-process-card]');
                    if (card) card.open = true;
                }
                ok = false;
            }
            if (stepTypeByIndex.includes('RAID_CONFIGURATION') && rcDiskGroupTbody) {
                // 디스크 묶음(U4-1-1) — 진리표가 막지 못하는 두 상태만 사전 차단: pre-fill 로 카드가 소실된 채 RAID 묶음이 남은 경우 ·
                // 개수 미달 / 미입력. 문구는 서버 @AssertTrue · DiskGroupRules 와 같다.
                const rows = diskGroupRows();
                if (!selectedRaidCard() && rows.some(rowBuildsRaid)) {
                    const container = form.querySelector('[data-error-field="raidCardPresentWhenRequired"]');
                    if (container) paintFieldError(container, MSG_CARD_REQUIRED);
                    ok = false;
                }
                let countError = false;
                rows.forEach(row => {
                    const countInput = row.querySelector('.dgCount');
                    const value = intOrNull(countInput.value);
                    const rule = rowBuildsRaid(row) ? rowMemberRule(row, selectedRaidCard()) : null;
                    if (value == null || value < 1 || !countAdmitted(rule, row.querySelector('.dgCountMode').value, value)) {
                        countInput.classList.add('has-error');
                        countError = true;
                    }
                    const capMode = row.querySelector('.dgCapacityMode').value;
                    const size = intOrNull(row.querySelector('.dgCapacitySize').value);
                    if (capMode === 'SPECIFIED' && (size == null || size < 1)) {
                        row.querySelector('.dgCapacitySize').classList.add('has-error');
                        countError = true;
                    }
                });
                const hddNvme = rows.filter(row => row.querySelector('.dgType').value === 'HDD' && row.querySelector('.dgTransport').value === 'NVME');
                if (hddNvme.length) {
                    const container = form.querySelector('[data-error-field="diskGroups"]');
                    if (container) paintFieldError(container, (rows.indexOf(hddNvme[0]) + 1) + '번 묶음: ' + MSG_HDD_NO_NVME);
                    ok = false;
                }
                if (countError) {
                    const container = form.querySelector('[data-error-field="diskGroups"]');
                    if (container) paintFieldError(container, '디스크 묶음의 개수가 비었거나 카드가 만들 수 있는 구성 대수에 맞지 않습니다. 직접 지정한 용량도 확인해야 합니다.');
                    ok = false;
                }
                const duplicates = markDuplicateDiskGroups();
                if (duplicates.length) {
                    const container = form.querySelector('[data-error-field="diskGroups"]');
                    const first = duplicates[0];
                    if (container) paintFieldError(container, first.no + '번 묶음이 ' + first.sameAsNo + '번 묶음과 같은 규칙입니다. 조건 하나를 바꾸거나 행을 지워야 합니다.');
                    ok = false;
                }
                // HF32 CP5 N-1 · N-2 — markDuplicateDiskGroups 가 중복 아닌 행의 레벨 강조를 지우므로 그 뒤에 둔다. 저장본의 레벨이 지금 잠긴 선택지면(옛 MPT IR 카드의 RAID5 등) 서버보다 먼저 막는다. 사유는 잠금 title 그대로다
                // (blockReasons = RaidCard.definableLevelBlockReason, 서버 DiskGroupRules 와 같은 문장).
                const lockedLevelRow = rows.find(row => {
                    const opt = selectedOption(row.querySelector('.dgLevel'));
                    return opt && opt.value && opt.disabled;
                });
                if (lockedLevelRow) {
                    const levelSel = lockedLevelRow.querySelector('.dgLevel');
                    levelSel.classList.add('has-error');
                    const container = form.querySelector('[data-error-field="diskGroups"]');
                    if (container) paintFieldError(container, (rows.indexOf(lockedLevelRow) + 1) + '번 묶음: ' + (selectedOption(levelSel).title || ''));
                    ok = false;
                }
                // 규칙 8 — 도달 불가 행이 있으면 제출하지 않는다(UI 1차 차단 · CP5 F-5). 문구는 서버 unreachableRule 의 400 문장과 같다.
                const unreachable = unreachableDiskGroupFindings();
                if (unreachable.message) {
                    const container = form.querySelector('[data-error-field="diskGroups"]');
                    if (container) paintFieldError(container, unreachable.message);
                    ok = false;
                }
                // 역할 · 우선순위(U4-1-2) — 진리표가 잠그지만 pre-fill · 경합으로 남을 수 있는 상태의 안전망. 문구는 서버와 같다.
                const osRows = rows.filter(row => row.querySelector('.dgRole').value === 'OS');
                if (osRows.length > 1) {
                    const container = form.querySelector('[data-error-field="diskGroups"]');
                    if (container) paintFieldError(container, (rows.indexOf(osRows[1]) + 1) + '번 묶음: ' + (rows.indexOf(osRows[0]) + 1) + MSG_OS_FIXED_ELSEWHERE);
                    ok = false;
                }
                const priorityDuplicates = duplicatePriorityRows();
                if (priorityDuplicates.length) {
                    const container = form.querySelector('[data-error-field="volumePriorityDistinct"]');
                    if (container) paintFieldError(container, priorityDuplicates[0].no + '번 행이 ' + priorityDuplicates[0].sameAsNo + '번 행과 같은 종류와 전송 조합입니다. 하나를 바꾸거나 지워야 합니다.');
                    ok = false;
                }
                const priorityHddNvme = priorityRows().filter(row => row.querySelector('.vpType').value === 'HDD' && row.querySelector('.vpTransport').value === 'NVME');
                if (priorityHddNvme.length) {
                    const container = form.querySelector('[data-error-field="volumePriorities"]');
                    if (container) paintFieldError(container, (priorityRows().indexOf(priorityHddNvme[0]) + 1) + '번 행: ' + MSG_HDD_NO_NVME);
                    ok = false;
                }
                // OS 설치 단계가 있으면 OS 볼륨이 정의서만으로 정해져야 한다(SettingSaveRequest.isOsVolumeDeterminable 의 1차 차단).
                // 묶음 0(NONE)은 아래 카드 바깥 검사가 OS 설치 카드에서 막는다. 후보 문제(NO_CANDIDATE · NO_RAID_CANDIDATE · HF32)와
                // '우선순위에 따름' 의 우선순위 행 부재는 원인이 보이는 이 카드에서 막는다.
                if (stepTypeByIndex.includes('OS_INSTALLATION') && rows.length > 0) {
                    const kind = describeOsVolumeTarget().kind;
                    const byPriority = kind === 'BY_PRIORITY';
                    if (osInstallBlockedBy(kind)) {
                        // 원인은 묶음 표다. 사유는 묶음 표 아래 안내 줄(rcNoOsCandidateHint, is-danger)이 이미 말하므로 문장을 덧붙이지 않고
                        // 묶음 표만 강조한다(HF32 CP5 O-4: 같은 사실은 한 번, 강조는 원인 자리에).
                        const container = form.querySelector('[data-error-field="diskGroups"]');
                        if (container) container.classList.add('has-error');
                        ok = false;
                    } else if (byPriority && priorityRows().length === 0) {
                        const container = form.querySelector('[data-error-field="osVolumeDeterminable"]');
                        if (container) paintFieldError(container, MSG_PRIORITY_EMPTY_WITH_INSTALL);
                        ok = false;
                    }
                }
            }
            // HF32 — OS 설치 단계가 있는데 RAID 구성 단계가 없거나 묶음이 없으면(NONE) OS 설치 카드에서 막는다(isOsVolumeDeterminable 의 1차 차단).
            if (stepTypeByIndex.includes('OS_INSTALLATION') && describeOsVolumeTarget().kind === 'NONE') {
                // 안내 줄(oiOsVolumeRequirementHint)이 이미 같은 문장을 보이므로 오류 문장을 덧붙이지 않고 강조만 한다(같은 사실은 한 번).
                const container = form.querySelector('[data-error-field="osVolumeRequirement"]');
                if (container) {
                    container.hidden = false;
                    container.textContent = OS_VOLUME_TARGET_MESSAGES.NONE || '';
                    container.classList.add('has-error');
                }
                ok = false;
            }
            if (stepTypeByIndex.includes('OS_INSTALLATION') && oiPartitionTbody) {
                let sizeError = false;
                oiPartitionTbody.querySelectorAll('tr').forEach(row => {
                    const grow = row.querySelector('.pGrow').checked;
                    const size = intOrNull(row.querySelector('.pSize').value) || 0;
                    if (!grow && size <= 0) {
                        row.querySelector('.pSize').classList.add('has-error');
                        sizeError = true;
                    }
                });
                if (sizeError) {
                    const container = form.querySelector('[data-error-field="partitions"]');
                    if (container) paintFieldError(container, '파티션의 크기를 지정하거나 grow 를 체크해야 합니다.');
                    ok = false;
                }
                // U4-1-3 D7 — 고정 파티션 합이 OS 영역 볼륨 하한을 넘으면 막는다(하한을 알 때만 · 서버 isPartitionsWithinOsVolume 과 같은 판정).
                if (stepTypeByIndex.includes('RAID_CONFIGURATION') && partitionsOverOsVolume()) {
                    const container = form.querySelector('[data-error-field="partitionsWithinOsVolume"]');
                    if (container) paintFieldError(container, MSG_PARTITIONS_OVER);
                    ok = false;
                }
            }
            return ok;
        }

        /* ─────────────────────────── 제출 ─────────────────────────── */

        async function submitSetting() {
            if (window.FormError) window.FormError.clear(form);
            showBanner([]);

            const built = buildPayload();
            if (!precheck(built.payload, built.stepTypeByIndex)) return;

            const mode = form.dataset.mode;
            const endpoint = form.dataset.endpoint;
            const url = mode === 'edit' ? endpoint + '/' + form.dataset.settingId : endpoint;
            const method = mode === 'edit' ? 'PUT' : 'POST';

            let resp;
            try {
                resp = await fetch(url, {
                    method: method,
                    headers: {'Content-Type': 'application/json', 'Accept': 'application/json'},
                    body: JSON.stringify(built.payload)
                });
            } catch (e) {
                showBanner('서버와 통신할 수 없습니다.');
                return;
            }

            if (resp.ok) {
                // 201(생성) 은 Location 헤더가 상세 URL — 그리로 이동. 200(수정) 은 응답 id 로 상세 이동.
                const location = resp.headers.get('Location');
                if (location) {
                    window.location.href = location;
                    return;
                }
                const body = await resp.json().catch(() => null);
                window.location.href = body && body.id != null ? endpoint + '/' + body.id : endpoint;
                return;
            }

            const errBody = await resp.json().catch(() => ({message: '요청을 처리하지 못했습니다. 다시 시도해야 합니다.'}));
            renderServerErrors(errBody, built.stepTypeByIndex);
        }

        form.addEventListener('submit', e => {
            e.preventDefault();
            submitSetting();
        });

        /** 스크립트가 칸의 값을 바꿨음을 알린다. 브라우저는 스크립트가 바꾼 값에는 입력 사건을 내지 않는다. */
        function announceEdited(container) {
            if (container) container.dispatchEvent(new Event(FIELD_EDITED, {bubbles: true}));
        }

        // 제출이 막힌 뒤 값을 고치면 그 칸의 오류를 지운다(HF60). 다음 제출까지 남으면 값이 있는데도 필수 오류가 보인다.
        // 어느 칸의 것인지 가를 수 없어 단계 카드 본문에 붙인 오류는 지우지 않는다. 다시 제출하면 서버가 다시 판정한다.
        function clearEditedFieldError(event) {
            if (!(event.target instanceof Element) || !window.FormError) return;
            // 검색칸에 치는 글자는 값을 고른 것이 아니다. 목록을 좁힐 뿐이다.
            if (event.target.matches(SEARCH_BOXES)) return;
            const edited = event.target.closest('.has-error');
            if (!edited) return;
            if (edited.matches('.n-accordion-body, details[data-process-card]')) return;
            window.FormError.clearField(edited);
        }
        // 잡는 단계(capture)에서 듣는다. 칸마다의 실시간 검사가 그 뒤에 돌아, 고친 값이 여전히 틀리면 제 표시를 다시 단다.
        form.addEventListener('input', clearEditedFieldError, true);
        form.addEventListener('change', clearEditedFieldError, true);
        // 스크립트가 값을 바꾼 자리(기본 파티션 채우기, 줄 지우기)는 입력 사건이 나지 않아 announceEdited 로 알린다.
        form.addEventListener(FIELD_EDITED, clearEditedFieldError);

        /* ─────────────────────────── 수정 폼 pre-fill ─────────────────────────── */

        // 단계 타입별 pre-fill — 비밀번호는 서버가 제거(keepExistingPassword=true 대체)한 상태로 온다.
        /** FirmwareSelectionRequest({mode, firmwareId}) → 펌웨어 select 값 복원. */
        function prefillFirmwareSelector(select, selector) {
            if (!select || select.disabled) return; // 보드 AUTO 잠금 상태면 LATEST 고정이 이미 정답
            select.value = (selector && selector.mode === 'SPECIFIED' && selector.firmwareId != null)
                ? String(selector.firmwareId)
                : FIRMWARE_LATEST;
            const current = selectedOption(select);
            // 선택지에서 사라진 펌웨어(삭제, 비활성, 승인 취소)는 '최신 버전' 으로 바꿔 보이고 그 사실을 칸 아래에 알린다
            const gone = !current || current.disabled;
            if (gone) select.value = FIRMWARE_LATEST;
            const versions = (select === buBios ? savedFirmwareVersions.bios : savedFirmwareVersions.bmc) || {};
            setStaleFirmwareHint(select, gone, gone ? versions[String(selector.firmwareId)] : null);
        }

        const stepPrefillers = {
            BASIC_UPDATE: function (proc) {
                // 옛 '자동 감지' 저장본은 보드가 없어 아무것도 체크하지 않는다. 그대로는 저장할 수 없다(U10 Q2).
                // 더 고를 수 없는 보드(비활성, 휴지통)는 체크하지 않고 안내로 넘긴다.
                staleBoardIds = restoreSavedBoards((proc.boardModel || {}).boardModelIds || []);
                onBoardModelChange();
                prefillFirmwareSelector(buBios, proc.bios);
                prefillFirmwareSelector(buBmc, proc.bmc);
                // 기존 사용분의 deprecated 표시는 뱃지만 (modal 없음 — change 이벤트를 dispatch 하지 않는 이유)
                commitDeprecatedSelection(buBios);
                commitDeprecatedSelection(buBmc);
            },
            BASIC_SETTING: function (proc) {
                // 저장돼 있던 보드 선택. 펌웨어 업데이트 단계가 없던 옛 정의서가 그 단계를 넣을 때 이어받는다.
                savedBsBoardIds = (proc.boardModel || {}).boardModelIds || [];
                const ids = Array.isArray(proc.biosSettingTemplateIds) ? proc.biosSettingTemplateIds : [];
                savedBsTemplateIds = ids;
                // 선택지에서 사라진 템플릿(삭제 레이스)은 건너뛰고 경고만 한다
                const missing = setChosenTemplates(ids) > 0;
                if (missing && bsPrefillWarning) bsPrefillWarning.hidden = false;
                refreshBsTemplateRules();
            },
            RAID_CONFIGURATION: function (proc) {
                // U4-1-1 v2 — 저장본의 카드가 선택지에 없으면(삭제 · 비활성) 경고 줄을 보이고 값은 비운다 —
                // 조용히 다른 카드로 바꾸지 않는다. 그 상태로 저장하면 서버 @AssertTrue 가 잡는다.
                if (rcRaidCard) {
                    if (proc.raidCardId != null) {
                        rcRaidCard.value = String(proc.raidCardId);
                        const lost = rcRaidCard.value !== String(proc.raidCardId);
                        if (rcRaidCardPrefillWarning) rcRaidCardPrefillWarning.hidden = !lost;
                    }
                    commitDeprecatedSelection(rcRaidCard);
                }
                (proc.diskGroups || []).forEach(g => addDiskGroupRow(g));
                // 우선순위(U4-1-2) — 저장본이 있으면 그대로(빈 배열도 명시적 값), 없으면(구 저장본) addStep 이 채운 기본 행을 두고 알린다.
                const legacy = !Array.isArray(proc.volumePriorities) || (proc.diskGroups || []).some(g => !g.role);
                if (Array.isArray(proc.volumePriorities)) {
                    clearPriorityRows();
                    proc.volumePriorities.forEach(row => addPriorityRow(row));
                }
                if (rcPriorityPrefillWarning) rcPriorityPrefillWarning.hidden = !legacy;
                // E3.5-4 — 축 복원. 구 저장본(null)은 값을 임의로 채우지 않고 경고만(D-7 기본값 없는 필수 선택).
                if (proc.existingConfigPolicy) {
                    const policyRadio = document.querySelector('input[name="rcExistingPolicyRadio"][value="' + proc.existingConfigPolicy + '"]');
                    if (policyRadio) policyRadio.checked = true;
                } else if ((proc.diskGroups || []).some(g => g.raidLevel)) {
                    const policyWarn = document.getElementById('rcExistingPolicyPrefillWarning');
                    if (policyWarn) policyWarn.hidden = false;
                }
                applyDiskGroupConstraints();
            },
            OS_INSTALLATION: function (proc) {
                // 저장된 OS · ISO 를 셀렉트에 대입한다(프로그램적 대입은 change 미발화 → 파생 핸들러 직접 호출).
                // 지금 고를 수 없는 OS · ISO(비활성 · 삭제 · 지원 밖 · 등록 실패)면 대입이 맞지 않으니 칸에 알린다(E4-1-b-2 D-15).
                if (proc.osMetadataId != null && oiOsSelect) {
                    oiOsSelect.value = String(proc.osMetadataId);
                    const osOk = oiOsSelect.value === String(proc.osMetadataId) && !selectedOption(oiOsSelect).disabled;
                    if (!osOk) {
                        oiOsSelect.value = '';
                        paintFieldError(oiOsSelect, '저장된 OS 를 지금 고를 수 없습니다. 다시 골라야 합니다.');
                    }
                    onInstallOsChange();
                    commitDeprecatedSelection(oiOsSelect);   // 기존 사용분 deprecated 뱃지 (modal 없음)
                }
                if (proc.isoId != null && oiIsoMiller && oiOsSelect && oiOsSelect.value) {
                    // 프로그램적 고르기 — 확인 창 없이(셀렉트 미리 채우기와 같은 규칙). 지금 고를 수 없으면 칸에 알린다.
                    const item = isoItem(proc.isoId);
                    const isoOk = !!item && isoVisible(item) && item.dataset.blocked !== 'true';
                    if (isoOk) {
                        setChosenIso(proc.isoId);
                        showIsoDetail(proc.isoId);
                    } else {
                        isoItems().forEach(i => { const r = i.querySelector('input[type="radio"]'); if (r) r.checked = false; });
                        chosenIsoValue = '';
                        showIsoDetail(item && isoVisible(item) ? proc.isoId : '');
                        paintFieldError(oiIsoMiller.closest('[data-error-field="isoId"]'),
                            '저장된 ISO 를 지금 고를 수 없습니다. 다시 골라야 합니다.');
                    }
                }
                // E4-1-a-2 — Windows 계열: 설치 이미지(소스에 없으면 경고) · 비밀번호(서버가 값을 제거하고 keepExistingPassword=true 로 보낸다).
                if (proc.osFamily === 'WINDOWS') {
                    syncWindowsBlock();
                    if (oiWindowsImage && proc.imageName != null) {
                        oiWindowsImage.value = proc.imageName;
                        const matched = oiWindowsImage.value === proc.imageName;
                        if (!matched) oiWindowsImage.value = ''; // 소스에 없는 이미지 — 빈 칸이 아니라 placeholder 로(CP5 O-2)
                        if (oiWindowsImagePrefillWarning) {
                            oiWindowsImagePrefillWarning.hidden = matched;
                            if (!matched) {
                                oiWindowsImagePrefillWarning.textContent =
                                    '저장된 설치 이미지가 현재 설치 소스에 없습니다: ' + proc.imageName + '. 다시 선택해야 합니다.';
                            }
                        }
                    }
                    if (proc.administratorPassword && proc.administratorPassword.keepExistingPassword) markWinAdminHasExisting();
                }
                // E4-1-b-2 — 리눅스 계열: 시간대 · 파티션 · 사용자(비밀번호는 서버가 제거해 보낸다) · RHEL 고유값.
                if (proc.osFamily === 'RHEL_BASED' || proc.osFamily === 'DEBIAN_BASED') {
                    if (proc.timezone && proc.timezone.timezone) {
                        const tz = proc.timezone.timezone;
                        const slash = tz.indexOf('/');
                        if (slash > 0 && oiTzRegion) {
                            oiTzRegion.value = tz.substring(0, slash);
                            filterTzCities(tz.substring(slash + 1));
                        }
                    }
                    if (proc.timezone) document.getElementById('oiIsUtc').checked = pickBool(proc.timezone, 'isUTC', 'utc');
                    if (oiPartitionTbody) oiPartitionTbody.innerHTML = '';
                    (proc.partitions || []).forEach(p => addPartitionRow(p));
                    (proc.users || []).forEach(u => addUserRow(u, !!(u && u.keepExistingPassword)));
                }
                if (proc.osFamily === 'RHEL_BASED') {
                    if (proc.rootPassword && proc.rootPassword.keepExistingPassword) markRootHasExisting();
                    if (oiEnvironmentList && proc.environmentId != null) {
                        chooseEnvironment(proc.environmentId);
                        applyPackageGroupFilter();
                        const chosen = (proc.packageGroupIds || []).map(String);
                        form.querySelectorAll('.n-pkg-group:not(.unavailable) input[type="checkbox"]').forEach(chk => {
                            chk.checked = chosen.indexOf(chk.value) >= 0;
                        });
                        refreshPkgToggleAll();
                    }
                    document.getElementById('oiKdump').checked = pickBool(proc, 'isKDumpEnabled', 'kdumpEnabled');
                    const ssh = document.getElementById('oiAllowSshRoot');
                    if (ssh && oiAllowSshBox && !oiAllowSshBox.hidden) ssh.checked = !!proc.allowSshRoot;
                }
                if (proc.osFamily === 'DEBIAN_BASED') {
                    document.getElementById('oiHostname').value = proc.hostname || '';
                    oiInstallSsh.checked = proc.installSshServer !== false;
                    oiAllowSshPassword.checked = proc.allowSshPassword !== false;
                    syncSshPasswordLock();
                }
            },
            OS_SETTING: function (proc) {
                if (proc.selinuxMode) document.getElementById('osSelinuxMode').value = proc.selinuxMode;
                (proc.services || []).forEach(svc => addServiceRow({
                    name: svc && svc.name ? svc.name : '',
                    action: svc && svc.action ? svc.action : 'ENABLE'
                }));
                document.getElementById('osAdditionalPackages').value =
                    (proc.additionalPackages || []).join(', ');
                osScripts.splice(0, osScripts.length, ...(proc.scripts || [])
                    .map(script => ({fileName: script.fileName || '', content: script.content || ''})));
                renderScripts();
                syncOsSelectionLock();
            }
        };

        function initEditPrefill() {
            if (form.dataset.mode !== 'edit') return;
            const initial = window.SETTING_INITIAL;
            if (!initial || !initial.json) return;
            let data;
            try {
                data = JSON.parse(initial.json);
            } catch (e) {
                console.warn('[settingForm] initialSettingJson 파싱 실패:', e);
                showBanner('기존 정의서 데이터를 불러오지 못했습니다. 새로 입력해야 합니다.');
                return;
            }
            if (data.name) document.getElementById('settingName').value = data.name;
            if (data.firmwareVersions) savedFirmwareVersions = data.firmwareVersions;
            if (data.boardNames) savedBoardNames = data.boardNames;
            (Array.isArray(data.processList) ? data.processList : []).forEach(proc => {
                const type = proc && proc.type;
                if (!type || !cardOf(type)) return;
                addStep(type);
                const prefiller = stepPrefillers[type];
                if (prefiller) prefiller(proc);
            });
            // pre-fill 말미 재평가 — BASIC_UPDATE 의 보드 복원은 change 미발화(프로그램적 대입)라
            // 단계 pre-fill 순서와 무관하게 최종 보드 상태 기준으로 템플릿 규칙을 정렬한다
            // (저장본은 서버 검증 통과분이라 위반 해제는 발동하지 않는다. 더 고를 수 없는 보드의 템플릿만 풀리고 안내가 그 이름을 싣는다).
            refreshStaleBoardHint(savedBsTemplateIds);
            refreshBsTemplateRules();
            openInitialBoardView();
        }

        initEditPrefill();
    });
})();
