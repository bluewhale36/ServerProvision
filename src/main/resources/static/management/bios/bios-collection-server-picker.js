/* ============================================================
   BIOS 파일 관리의 펌웨어 칸에서 여는 서버 고르기 창. 조회 창이다(검색칸, 조회 조건 창, 조회 표).
   - 조각 받기, 검색, 줄 고르기는 조회 창의 공용 동작(global/picker-search.js)이 한다.
     여기서는 창을 여닫고, 고른 서버를 폼의 숨은 값에 싣고, 아래 줄의 문장과 [수집 시작] 을 맞춘다.
   - 여는 버튼(data-server-picker-opener)은 실시간 갱신으로 바뀌는 영역 안에 있어 문서에 위임해 듣는다.
   - 제출은 전역 가로채기(form-submit.js)가 맡는다. 거절되면(창을 연 뒤 그 서버가 고를 수 없게 됐다) 안내 창이
     사유를 보이고, 이 창은 지금 조건으로 표를 다시 받는다. 그 줄은 막힌 줄이 되어 선택이 풀린다.
   - 바깥의 어두운 자리를 눌러도 닫히지 않는다. Esc 는 조회 조건 창이 열려 있으면 그 창만 닫는다.
   ============================================================ */
(function () {
    'use strict';

    const overlay = document.getElementById('firmwareCollectionPicker');
    if (!overlay || !window.PickerSearch) return;

    const body = overlay.querySelector('[data-server-picker-body]');
    const form = overlay.querySelector('[data-server-picker-form]');
    const choice = overlay.querySelector('[data-server-picker-choice]');
    const status = overlay.querySelector('[data-server-picker-status]');
    const submit = overlay.querySelector('[data-server-picker-submit]');
    const subject = overlay.querySelector('[data-server-picker-subject]');

    /* 고르기 전에는 [수집 시작] 을 막고 그 까닭을 아래 줄에 보인다. 고를 수 있는 줄이 하나도 없으면 문장을 비운다
       (표나 빈 자리가 까닭을 말한다). */
    function onSelect(row) {
        choice.value = row ? row.getAttribute('data-picker-id') : '';
        submit.disabled = !row;
        if (row) {
            status.textContent = status.getAttribute('data-chosen') + row.getAttribute('data-picker-name');
        } else {
            status.textContent = body.querySelector('[data-picker-row]') ? status.getAttribute('data-prompt') : '';
        }
    }

    const picker = window.PickerSearch.attach(body, {onSelect: onSelect});

    let opening = 0;

    /* 조각을 받은 뒤에 창을 보인다. 먼저 보이면 검색칸이 생기기 전에 친 글자가 버려진다(S25-8 CP5 P-2).
       받는 사이 다른 버튼을 눌렀거나 닫았으면 앞의 것은 보이지 않는다. */
    async function open(opener) {
        const mine = ++opening;
        form.setAttribute('action', opener.getAttribute('data-action-url'));
        subject.textContent = opener.getAttribute('data-subject') || '';
        body.replaceChildren();
        onSelect(null);
        await picker.open(opener.getAttribute('data-fetch-url'));
        if (mine !== opening) return;
        overlay.hidden = false;
        /* 창은 맨 위에서 시작하고, 열자마자 친 글자가 검색칸에 들어간다 */
        const card = overlay.querySelector('[role="dialog"]');
        if (card) card.scrollTop = 0;
        const q = body.querySelector('[data-picker-q]');
        if (q) q.focus({preventScroll: true});
    }

    function close() {
        opening++;
        overlay.hidden = true;
        picker.cancel();
        body.replaceChildren();
        onSelect(null);
    }

    document.addEventListener('click', function (event) {
        const opener = event.target.closest('[data-server-picker-opener]');
        if (opener) {
            open(opener);
            return;
        }
        if (event.target.closest('[data-server-picker-close]')) close();
    });

    /* Esc 는 맨 위의 것 하나만 닫는다. 조회 조건 창이 열려 있으면 그 창을, 거절 안내 창이 떠 있으면 그 창을 닫고
       이 창은 남는다(S25-8 CP5 P-1). 안내 창이 제 처리로 닫히기 전에 판단하려고 잡는 단계에서 듣는다. */
    document.addEventListener('keydown', function (event) {
        if (event.key !== 'Escape' || overlay.hidden) return;
        if (overlay.querySelector(':popover-open')) return;
        const notice = document.getElementById('global-error-modal');
        if (notice && !notice.hidden) return;
        close();
    }, true);

    /* 전역 거절 처리기를 감싸 이 창의 제출이 거절됐을 때만 표를 다시 받는다. 등록 순서에 기대지 않으려고
       error-modal.js 가 처리기를 만든 뒤(DOMContentLoaded)에 감싼다(삭제 거절 창의 선례). */
    document.addEventListener('DOMContentLoaded', function () {
        const base = window.AsyncSubmitResult;
        if (!base) return;
        window.AsyncSubmitResult = Object.assign({}, base, {
            onRejected: function (rejected, statusCode, payload) {
                base.onRejected(rejected, statusCode, payload);
                if (rejected === form && !overlay.hidden) picker.refresh();
            }
        });
    });
})();
