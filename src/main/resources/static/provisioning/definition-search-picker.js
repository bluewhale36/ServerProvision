/* ============================================================
   정의서 고르기 모달 공용 동작 (R20) — 서버 단건(definition-picker.js) · 그룹 일괄(group-definition-picker.js).
   ─────────────────────────────────────────────────────────
   조각 받기, 검색, 결과 영역 갈아끼우기, 한 줄 고르기는 조회 창의 공용 동작(global/picker-search.js)이 한다(S25-8).
   여기에는 정의서 창에만 있는 것이 남는다. 고른 줄의 내용 펼치기와 정의서 문장이다.
   고른 뒤에 무엇이 열리고 닫히는지(잠김 · 적용 대상 0)는 모달마다 달라 onSelect 콜백이 맡는다.

   · 검색칸은 이름만 · Enter 로 검색한다. 옆 [Search] 는 조회 조건 창(popover)을 열고, 창 하단 [검색] 이 이름 · 대상 보드 ·
     단계 구성 · 할당 가능 · 등록 시각을 한 번에 적용한다(목록 화면의 조회 띠와 같은 쓰임). 창은 갈아끼우지 않아 고른 조건이 남는다.
   · 새 결과에 고른 정의서가 있으면 선택을 유지하고, 없으면 푼다. 잠긴 정의서도 골라져 사유가 펼쳐진다.
   ============================================================ */
window.DefinitionSearchPicker = (function () {
    'use strict';

    const MESSAGES = {
        load: '정의서를 불러오지 못했습니다. 다시 시도해야 합니다.',
        search: '검색하지 못했습니다. 다시 시도해야 합니다.'
    };

    /**
     * body : 모달의 내용 컨테이너. onSelect(row | null) : 고른 행이 바뀔 때마다(풀릴 때 null).
     * 반환 { open(url), refresh() } — open 은 모달을 열 때마다 부른다(매번 처음 상태로). refresh 는 지금 조건 그대로
     * 결과만 다시 받는다 — 서버가 제출을 거절해 화면 판정이 낡았을 때 쓴다.
     */
    function attach(body, onSelect) {
        function expand(row) {
            const selectedId = row ? row.getAttribute('data-definition-id') : null;
            body.querySelectorAll('[data-picker-panel]').forEach(function (panel) {
                panel.hidden = panel.getAttribute('data-picker-panel') !== selectedId;
            });
            const empty = body.querySelector('[data-picker-detail-empty]');
            if (empty) empty.hidden = !!row;
            onSelect(row);
        }

        const picker = window.PickerSearch.attach(body, {
            idAttr: 'data-definition-id',
            messages: MESSAGES,
            onSelect: expand
        });
        return {open: picker.open, refresh: picker.refresh};
    }

    return {attach: attach};
})();
