/* ============================================================
   조회 창의 공용 동작 (S25-8). 정의서 고르기 창 둘, BIOS 자료 수집의 서버 고르기 창, BIOS 펌웨어 승인 창이 함께 쓴다.
   화면의 이름을 모르고 표지만 본다.
     data-picker-q        검색칸. Enter 로 검색한다
     data-picker-filter   조회 조건 창(popover). 안의 체크 칩과 기간 두 칸이 조건이다
     data-picker-search   조건 창의 [검색]
     data-picker-results  검색할 때 갈아끼우는 영역. 검색칸과 조건 창은 그 밖에 있어 입력이 남는다
     data-picker-row      눌러서 고를 수 있는 줄(하나 고르기). 고를 수 없는 줄에는 달지 않는다
   - 검색은 창을 연 주소에 조건을 붙여 같은 조각을 다시 받고, 결과 영역만 갈아끼운다.
   - 늦게 온 응답은 버린다. 여는 때, 검색하는 때, 닫은 뒤 모두 같다.
   - 로그인 화면으로 돌려보내졌거나 거절된 응답은 끼워 넣지 않고 실패 문장을 보인다. 문장은 창의 마크업이 갖는다
     (data-load-failed, data-search-failed, 표 안에 넣을 꼴이 따로 있으면 template[data-picker-search-failed]).
   - 다시 받은 조각에 결과 영역이 없으면(그사이 막혔다) 내용 전부를 그 조각으로 바꾸고 선택을 푼다.
   - 한글을 조합하다 누른 Enter 는 조합이 끝나는 순간 검색한다(목록 화면의 처리와 같다).
   ============================================================ */
window.PickerSearch = (function () {
    'use strict';

    const RANGE_INPUTS = 'input[data-range-start], input[data-range-end]';

    async function fetchHtml(url) {
        const resp = await fetch(url, {headers: {'Accept': 'text/html'}, credentials: 'same-origin'});
        if (!resp.ok || resp.redirected) throw new Error(String(resp.status));
        return resp.text();
    }

    function withQuery(url, query) {
        if (!query) return url;
        return url + (url.indexOf('?') >= 0 ? '&' : '?') + query;
    }

    /**
     * body : 조회 조각이 들어가는 요소. opts 는 모두 선택이다.
     *   idAttr      줄의 식별자를 담은 속성. 기본 data-picker-id
     *   messages    {load, search} 실패 문장. 없으면 body 의 data-load-failed, data-search-failed
     *   onSelect    (row | null) 고른 줄이 바뀔 때마다
     *   onResults   () 결과 영역을 갈아끼운 뒤(실패 문장을 넣은 뒤에도)
     *   onMissing   () 다시 받은 조각에 결과 영역이 없을 때. 주면 내용을 갈아끼우지 않고 이것만 부른다
     * 반환 { open(url), adopt(url), refresh(), cancel() }
     *   open    조각을 받아 넣는다. 창을 열 때마다 부른다
     *   adopt   이미 들어 있는 조각을 쓴다. 다시 검색할 주소만 받는다
     *   refresh 지금 조건으로 결과만 다시 받는다
     *   cancel  받는 중인 응답을 버리게 한다. 창을 닫을 때 부른다
     */
    function attach(body, opts) {
        const options = opts || {};
        const idAttr = options.idAttr || 'data-picker-id';
        let baseUrl = null;
        let ticket = 0;
        let selectedId = null;
        let searchAfterComposition = false;

        function message(kind) {
            return (options.messages && options.messages[kind]) || body.getAttribute('data-' + kind + '-failed') || '';
        }

        function notice(text) {
            const p = document.createElement('p');
            p.className = 'n-detail-empty';
            p.textContent = text;
            return p;
        }

        function select(row) {
            selectedId = row ? row.getAttribute(idAttr) : null;
            body.querySelectorAll('[data-picker-row]').forEach(function (r) {
                const on = r === row;
                r.classList.toggle('n-lookup-row-selected', on);
                r.setAttribute('aria-selected', String(on));
            });
            if (options.onSelect) options.onSelect(row);
        }

        function params() {
            const sp = new URLSearchParams();
            const q = body.querySelector('[data-picker-q]');
            if (q && q.value.trim()) sp.set('q', q.value.trim());
            const panel = body.querySelector('[data-picker-filter]');
            if (panel) {
                panel.querySelectorAll('input[type="checkbox"]:checked').forEach(function (box) {
                    sp.append(box.name, box.value);
                });
                const from = panel.querySelector('input[data-range-start]');
                const to = panel.querySelector('input[data-range-end]');
                if (from && from.value) sp.set('from', from.value);
                if (to && to.value) sp.set('to', to.value);
            }
            return sp.toString();
        }

        function markPresets() {
            if (!window.ListRangePresets) return;
            body.querySelectorAll('[data-range-today]').forEach(function (holder) {
                window.ListRangePresets.mark(holder.parentElement);
            });
        }

        function syncRange() {
            const from = body.querySelector('input[data-range-start]');
            const to = body.querySelector('input[data-range-end]');
            if (!from || !to) return;
            if (to.value) from.max = to.value; else from.removeAttribute('max');
            if (from.value) to.min = from.value; else to.removeAttribute('min');
        }

        function hidePanel() {
            const panel = body.querySelector('[data-picker-filter]');
            if (panel && panel.matches(':popover-open')) panel.hidePopover();
        }

        async function open(url) {
            baseUrl = url;
            const mine = ++ticket;
            let html = null;
            try {
                html = await fetchHtml(url);
            } catch (e) {
                html = null;
            }
            if (mine !== ticket) return;
            if (html === null) body.replaceChildren(notice(message('load')));
            else body.innerHTML = html;
            markPresets();
            select(null);
        }

        function adopt(url) {
            baseUrl = url;
            ticket++;
            markPresets();
        }

        function cancel() {
            baseUrl = null;
            ticket++;
        }

        function showSearchFailure() {
            const results = body.querySelector('[data-picker-results]');
            if (results) {
                const shaped = body.querySelector('template[data-picker-search-failed]');
                results.replaceChildren(shaped ? shaped.content.cloneNode(true) : notice(message('search')));
            }
            if (options.onResults) options.onResults();
            select(null);
        }

        function replaceAll(html) {
            if (options.onMissing) {
                options.onMissing();
                return;
            }
            body.innerHTML = html;
            markPresets();
            select(null);
        }

        async function search() {
            if (!baseUrl) return;
            const mine = ++ticket;
            const url = withQuery(baseUrl, params());
            hidePanel();
            let html;
            try {
                html = await fetchHtml(url);
            } catch (e) {
                if (mine === ticket) showSearchFailure();
                return;
            }
            if (mine !== ticket) return;
            const fresh = new DOMParser().parseFromString(html, 'text/html').querySelector('[data-picker-results]');
            const results = body.querySelector('[data-picker-results]');
            if (!fresh || !results) {
                replaceAll(html);
                return;
            }
            /* 갈아끼우는 영역 안에 초점이 있었으면 그 요소가 사라져 초점이 창 밖으로 빠진다. 검색칸으로 옮긴다 */
            const focusInside = results.contains(document.activeElement);
            results.innerHTML = fresh.innerHTML;
            if (focusInside) {
                const q = body.querySelector('[data-picker-q]');
                if (q) q.focus({preventScroll: true});
            }
            if (options.onResults) options.onResults();
            select(selectedId
                ? body.querySelector('[data-picker-row][' + idAttr + '="' + CSS.escape(selectedId) + '"]')
                : null);
        }

        body.addEventListener('click', function (e) {
            if (e.target.closest('[data-picker-search]')) { search(); return; }
            if (e.target.closest('[data-range-preset]')) { setTimeout(function () { syncRange(); markPresets(); }, 0); return; }
            const row = e.target.closest('[data-picker-row]');
            if (row) select(row);
        });
        body.addEventListener('keydown', function (e) {
            if (e.key !== 'Enter' && e.key !== ' ') return;
            if (e.target.matches('[data-picker-q], ' + RANGE_INPUTS + ', [data-picker-filter] input[type="checkbox"]')) {
                if (e.key !== 'Enter') return;
                /* 폼 안에 놓인 창에서는 막지 않으면 제출로 번진다 */
                e.preventDefault();
                if (e.isComposing || e.keyCode === 229) { searchAfterComposition = true; return; }
                search();
                return;
            }
            const row = e.target.closest('[data-picker-row]');
            if (row) { e.preventDefault(); select(row); }
        });
        body.addEventListener('compositionend', function () {
            if (!searchAfterComposition) return;
            searchAfterComposition = false;
            /* 조합이 끝난 직후에는 입력칸의 값이 아직 확정 전일 수 있어 한 틱 뒤에 검색한다 */
            setTimeout(search, 0);
        });
        body.addEventListener('change', function (e) {
            if (e.target.matches(RANGE_INPUTS)) { syncRange(); markPresets(); }
        });

        return {open: open, adopt: adopt, refresh: search, cancel: cancel};
    }

    return {attach: attach};
})();
