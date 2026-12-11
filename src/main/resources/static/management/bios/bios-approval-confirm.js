/* ============================================================
   BIOS 펌웨어의 [승인] 과 [승인 취소] 를 확인 창을 거쳐 제출한다.
   - 창의 조각은 누를 때 서버에서 받는다. 템플릿과 정의서에 주는 영향을 그때 계산한다.
   - 승인 창의 템플릿 표는 조회 창에서 여럿 고르기다(S25-8). 창이 들어온 뒤 공용 동작 둘을 붙인다.
     global/picker-search.js 가 검색하고, global/picker-multi.js 가 고른 줄을 표의 맨 위 묶음에 모은다.
   - 확인을 누르면 창이 먼저 지워진다. 그래서 그 전에 위 묶음의 템플릿을 폼의 숨은 값으로 옮긴다.
     거절된 뒤 다시 열어 고르면 그때 고른 것만 실리도록, 옮기기 전과 창을 열 때 남은 숨은 값을 지운다.
   - 창 안에서 다시 검색한 응답에 표가 없으면(그사이 다른 최고 관리자가 승인해 막혔다) 창을 닫고 같은 주소로 다시 연다.
     이 창의 버튼은 지연 확인 창의 장치가 창을 넣을 때 한 번 묶으므로, 내용만 갈아끼우면 버튼이 죽는다.
   - 제출은 전역 가로채기(form-submit.js)가 맡는다.
   ============================================================ */
(function () {
    'use strict';

    const FIELD = 'templateIds';

    function clearChosen(form) {
        form.querySelectorAll('input[type="hidden"][name="' + FIELD + '"]').forEach(function (hidden) {
            hidden.remove();
        });
    }

    function carryChosen(form, templateIds) {
        clearChosen(form);
        templateIds.forEach(function (id) {
            const hidden = document.createElement('input');
            hidden.type = 'hidden';
            hidden.name = FIELD;
            hidden.value = id;
            form.appendChild(hidden);
        });
    }

    function openConfirm(form) {
        clearChosen(form);
        const url = form.getAttribute('data-confirm-url');
        let multi = null;

        /* 승인 취소 창과 막힌 승인 창에는 고르는 표가 없다. 그때는 아무것도 붙이지 않는다 */
        function wirePicker(context) {
            const area = context.modal.querySelector('[data-approval-picker]');
            if (!area || !window.PickerSearch || !window.PickerMulti) return null;
            multi = window.PickerMulti.attach(area);
            const picker = window.PickerSearch.attach(area, {
                onResults: multi.sync,
                onMissing: function () {
                    context.close();
                    openConfirm(form);
                }
            });
            picker.adopt(url);
            return picker.cancel;
        }

        ConfirmModal.openLazy(url, {
            afterInject: wirePicker,
            initialFocus: '[data-approval-picker] [data-picker-q]',
            beforeConfirm: function () {
                carryChosen(form, multi ? multi.chosenIds() : []);
                return true;
            },
            onConfirm: function () {
                ConfirmModal.approveAndSubmit(form);
            }
        });
    }

    document.addEventListener('DOMContentLoaded', function () {
        if (!window.ConfirmModal) return;
        ConfirmModal.bindFormSubmit('data-confirm-approval', openConfirm);
    });
})();
