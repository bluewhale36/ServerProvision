// S23-2-1 CP7 — BIOS 자료 [삭제] 확인 창. 업로드본은 지우면 되돌릴 수 없어(휴지통 없음) 한 번 묻고 보낸다.
// 호출측: form[data-confirm-material-delete] + data-resource-label("BIOS F44 메뉴 자료").
(function () {
    'use strict';
    const TEMPLATE = '{resource}을(를) 지우시겠습니까? 지운 자료는 되돌릴 수 없습니다.';
    const DEFAULT_MSG = '이 BIOS 자료를 지우시겠습니까? 지운 자료는 되돌릴 수 없습니다.';

    document.addEventListener('DOMContentLoaded', function () {
        if (!window.ConfirmModal) return;
        ConfirmModal.bindFormSubmit('data-confirm-material-delete', function (form) {
            ConfirmModal.open('confirmMaterialDelete', {
                title: 'BIOS 자료 지우기',
                message: ConfirmModal.composeMessage(form, TEMPLATE, DEFAULT_MSG),
                confirmLabel: '지우기',
                confirmClass: 'n-btn-danger',
                onConfirm: function () { ConfirmModal.approveAndSubmit(form); }
            });
        });
    });
})();
