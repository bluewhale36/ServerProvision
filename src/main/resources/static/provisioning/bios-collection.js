/* ============================================================
   서버 개요의 BIOS 자료 수집에서 펌웨어 고르기 창을 여닫는다. 고를 펌웨어는 창에 이미 그려져 있다.
   - 여는 버튼(data-collection-opener)은 실시간 갱신으로 바뀌는 영역 안에 있을 수 있어 문서에 위임해 듣는다.
   - 제출은 전역 가로채기(form-submit.js)가 맡는다.
   BIOS 파일 관리의 서버 고르기 창은 조회 창이라 따로 있다(management/bios/bios-collection-server-picker.js, S25-8).
   ============================================================ */
(function () {
    'use strict';

    const PICKER = 'biosCollectionPicker';

    function shownPicker() {
        return document.querySelector('[data-collection-picker]:not([hidden])');
    }

    /* 닫았다 다시 연 창에 앞서 고른 것이 남으면 Enter 한 번으로 굽기가 시작된다. 여닫을 때마다 비운다. */
    function clearChoice(overlay) {
        overlay.querySelectorAll('[data-collection-choice]').forEach(function (radio) {
            radio.checked = false;
        });
    }

    /* 고르기 전에는 [수집 시작] 을 막고 그 까닭을 한 줄로 보인다. 고르지 않은 제출을 브라우저의 기본 안내에 맡기지 않는다.
       고를 수 있는 것이 하나도 없으면 고르라는 줄을 감춘다(목록 자리가 까닭을 말한다). */
    function syncSubmit(overlay) {
        const chosen = !!overlay.querySelector('[data-collection-choice]:checked');
        const selectable = !!overlay.querySelector('[data-collection-choice]:not(:disabled)');
        const submit = overlay.querySelector('[data-collection-submit]');
        const prompt = overlay.querySelector('[data-collection-prompt]');
        if (submit) submit.disabled = !chosen;
        if (prompt) prompt.classList.toggle('n-hint-hidden', chosen || !selectable);
    }

    function open() {
        const overlay = document.getElementById(PICKER);
        if (!overlay) return;
        clearChoice(overlay);
        syncSubmit(overlay);
        overlay.hidden = false;
        /* 창은 맨 위에서 시작한다. 무엇을 굽는지와 안내를 먼저 읽게 한다. 초점을 주면서 목록 가운데로 내려가지 않는다. */
        const card = overlay.querySelector('[role="dialog"]');
        if (card) card.scrollTop = 0;
        const first = overlay.querySelector('[data-collection-choice]:not(:disabled)');
        if (first) first.focus({preventScroll: true});
    }

    function close(overlay) {
        overlay.hidden = true;
        clearChoice(overlay);
        syncSubmit(overlay);
    }

    document.addEventListener('change', function (event) {
        const overlay = event.target.closest('[data-collection-picker]');
        if (overlay && event.target.matches('[data-collection-choice]')) {
            syncSubmit(overlay);
        }
    });

    document.addEventListener('click', function (event) {
        const opener = event.target.closest('[data-collection-opener]');
        if (opener) {
            open();
            return;
        }
        const closer = event.target.closest('[data-collection-close]');
        if (closer) {
            close(closer.closest('[data-collection-picker]'));
        }
    });

    document.addEventListener('keydown', function (event) {
        const overlay = shownPicker();
        if (event.key === 'Escape' && overlay) {
            close(overlay);
        }
    });
})();
