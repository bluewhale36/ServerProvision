/* ============================================================
   조회 창에서 여럿 고르기 (S25-8). 표 하나에 묶음이 둘이다. 고른 줄은 위 묶음에 모이고, 아래 묶음에는 검색 결과 가운데
   고르지 않은 줄이 보인다. 조각 받기와 검색은 global/picker-search.js 가 하고, 여기서는 줄을 옮기고 맞춘다.
   화면의 이름을 모르고 표지만 본다.
     data-picker-chosen        위 묶음(tbody). 고른 줄의 사본을 든다
     data-picker-results       아래 묶음(tbody). 검색할 때 갈아끼워진다. 서버가 조건에 맞는 줄 전부를 준다
     data-picker-id            줄의 식별자
     data-picker-selectable    고를 수 있는 줄에만 단다. 세는 것과 옮기는 것은 이 표지가 달린 줄만이다
     data-picker-hold          고를 수는 있지만 처음 고르기에서 빼는 줄
     data-picker-kept          처음부터 고른 줄인데 지금은 고를 수 없는 줄의 사본(U12). 위 묶음에 남아 풀 수는 있지만 다시 고를 수는 없다
     data-picker-check         줄의 체크 칸
     data-picker-all           머리의 체크 칸
     data-picker-clear         모두 해제
     data-picker-chosen-count  위 묶음의 머리 글자. data-template 의 {n} 자리에 수를 넣는다
     data-picker-chosen-empty  위 묶음이 비었을 때 보이는 줄
     data-picker-all-chosen    검색 결과가 모두 위 묶음에 있을 때 보이는 묶음
   - 아래 묶음은 늘 마지막 응답의 줄 전부를 들고, 고른 줄은 지우지 않고 숨긴다. 그래서 체크를 푼 줄은 지금 조건에
     맞으면 제자리에 다시 보이고, 맞지 않으면 보이지 않는다. 체크를 바꿀 때 서버에 다시 묻지 않는다.
   - 체크와 위 묶음은 늘 같다. 서버는 어느 줄도 체크한 채로 그리지 않는다.
   ============================================================ */
window.PickerMulti = (function () {
    'use strict';

    const SELECTABLE = 'tr[data-picker-id][data-picker-selectable]';

    /**
     * root : 표와 검색칸이 든 요소. 붙이는 순간 아래 묶음의 고를 수 있는 줄을 위 묶음으로 올린다(처음 고르기, data-picker-hold 는 뺀다).
     * opts 는 모두 선택이다(U12).
     *   initialIds  처음에 위 묶음에 올릴 줄의 식별자. 주면 '고를 수 있는 줄 모두 올리기' 대신 이것만 올린다.
     *               지금은 고를 수 없는 줄이어도 올린다(유지 사본). 고른 것이 말없이 빠지지 않게 한다
     *   onChange    (chosenIds) 사용자가 고른 줄을 바꾼 뒤마다. 줄의 고를 수 있음을 바꾼 쪽은 render 로 다시 센다
     * 반환 { sync(), chosenIds(), render() }. sync 는 아래 묶음이 갈아끼워진 뒤 부른다.
     */
    function attach(root, opts) {
        const options = opts || {};
        const chosenBody = root.querySelector('[data-picker-chosen]');

        function resultsBody() {
            return root.querySelector('[data-picker-results]');
        }

        function chosenRows() {
            return Array.from(chosenBody.querySelectorAll('tr[data-picker-id]'));
        }

        function chosenIds() {
            return chosenRows().map(function (row) { return row.getAttribute('data-picker-id'); });
        }

        function originOf(id) {
            return resultsBody().querySelector('tr[data-picker-id="' + CSS.escape(id) + '"]');
        }

        function openRows() {
            return Array.from(resultsBody().querySelectorAll(SELECTABLE)).filter(function (row) { return !row.hidden; });
        }

        function check(row) {
            return row.querySelector('[data-picker-check]');
        }

        /* kept 면 고를 수 없는 줄의 유지 사본이다. 사유 글자는 그대로 두고, 풀 수 있게 체크를 연다 */
        function copyOf(origin, kept) {
            const copy = origin.cloneNode(true);
            copy.hidden = false;
            check(copy).checked = true;
            if (kept) {
                copy.setAttribute('data-picker-selectable', 'true');
                copy.setAttribute('data-picker-kept', 'true');
                copy.classList.remove('n-lookup-row-disabled');
                check(copy).disabled = false;
            }
            return copy;
        }

        function lift(origin, kept) {
            chosenBody.appendChild(copyOf(origin, kept));
            origin.hidden = true;
            check(origin).checked = false;
        }

        function drop(copy) {
            const origin = originOf(copy.getAttribute('data-picker-id'));
            copy.remove();
            if (origin) origin.hidden = false;
        }

        function render() {
            const count = chosenRows().length;
            const open = openRows().length;
            const label = root.querySelector('[data-picker-chosen-count]');
            if (label) label.textContent = label.getAttribute('data-template').replace('{n}', String(count));
            const empty = root.querySelector('[data-picker-chosen-empty]');
            if (empty) empty.hidden = count > 0;
            const clear = root.querySelector('[data-picker-clear]');
            if (clear) clear.disabled = count === 0;
            const results = resultsBody();
            const served = results.querySelectorAll('tr[data-picker-id]').length;
            const shown = Array.from(results.querySelectorAll('tr[data-picker-id]'))
                .filter(function (row) { return !row.hidden; }).length;
            const allChosen = root.querySelector('[data-picker-all-chosen]');
            if (allChosen) allChosen.hidden = !(served > 0 && shown === 0);
            const all = root.querySelector('[data-picker-all]');
            if (all) {
                all.checked = count > 0 && open === 0;
                all.indeterminate = count > 0 && open > 0;
                all.disabled = count === 0 && open === 0;
            }
        }

        /* 아래 묶음이 갈아끼워진 뒤. 고른 템플릿이 응답에 있으면 새 모습으로 맞추고 아래에서는 숨긴다.
           그사이 고를 수 없게 됐으면 위 묶음에서 뺀다. 응답에 없으면(지금 조건에 맞지 않는다) 고른 채 둔다. */
        function sync() {
            chosenRows().forEach(function (copy) {
                const origin = originOf(copy.getAttribute('data-picker-id'));
                if (!origin) return;
                const kept = copy.hasAttribute('data-picker-kept');
                if (!origin.hasAttribute('data-picker-selectable') && !kept) {
                    copy.remove();
                    return;
                }
                copy.replaceWith(copyOf(origin, kept && !origin.hasAttribute('data-picker-selectable')));
                origin.hidden = true;
            });
            render();
        }

        /* 줄이 옮겨간 뒤의 초점. 그 묶음에서 보이고 막히지 않은 다음 줄, 없으면 앞 줄, 그것도 없으면 검색칸.
           옮겨간 줄을 따라가지 않아야 아래 묶음에서 여럿을 이어 고를 수 있다. */
        function focusNear(rows, index) {
            const next = rows[index] || rows[index - 1];
            const target = next ? check(next) : root.querySelector('[data-picker-q]');
            if (target) target.focus({preventScroll: true});
        }

        function changed() {
            if (options.onChange) options.onChange(chosenIds());
        }

        function toggle(row) {
            if (chosenBody.contains(row)) {
                const index = chosenRows().indexOf(row);
                drop(row);
                render();
                focusNear(chosenRows(), index);
                changed();
                return;
            }
            const index = openRows().indexOf(row);
            lift(row, false);
            render();
            focusNear(openRows(), index);
            changed();
        }

        function clearAll() {
            chosenRows().forEach(drop);
            render();
            changed();
        }

        /* 머리의 체크 칸. 누르기 전의 모습으로 할 일을 정한다. 모두 고른 모습이었으면 모두 해제이고,
           아니면 아래 묶음에 보이는 고를 수 있는 줄을 모두 올린다. */
        function toggleAll(wasAllChosen) {
            if (wasAllChosen) clearAll();
            else {
                openRows().forEach(function (row) { lift(row, false); });
                render();
                changed();
            }
        }

        root.addEventListener('change', function (e) {
            if (e.target.matches('[data-picker-check]')) {
                const row = e.target.closest(SELECTABLE);
                if (row) toggle(row);
                return;
            }
            if (e.target.matches('[data-picker-all]')) {
                toggleAll(chosenRows().length > 0 && openRows().length === 0);
            }
        });
        root.addEventListener('click', function (e) {
            if (e.target.closest('[data-picker-clear]')) {
                clearAll();
                const q = root.querySelector('[data-picker-q]');
                if (q) q.focus({preventScroll: true});
                return;
            }
            /* 줄의 빈 자리를 눌러도 체크가 바뀐다. 체크 칸, 이름(라벨), 링크, 버튼은 제 동작이 있어 건너뛴다 */
            if (e.target.closest('a, button, input, label')) return;
            const row = e.target.closest(SELECTABLE);
            if (row && root.contains(row)) check(row).click();
        });

        if (options.initialIds) {
            Array.from(resultsBody().querySelectorAll('tr[data-picker-id]'))
                .filter(function (row) { return options.initialIds.indexOf(row.getAttribute('data-picker-id')) >= 0; })
                .forEach(function (row) { lift(row, !row.hasAttribute('data-picker-selectable')); });
        } else {
            openRows().filter(function (row) { return !row.hasAttribute('data-picker-hold'); })
                .forEach(function (row) { lift(row, false); });
        }
        render();
        return {sync: sync, chosenIds: chosenIds, render: render};
    }

    return {attach: attach};
})();
