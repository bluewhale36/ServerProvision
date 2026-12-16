/* ============================================================
   활성 상태 토글 확인 창 (지연 로드). confirm-deprecate.js 와 같은 꼴이다.
   호출측 : form[data-confirm-toggle="enable|disable"] + data-resource-label
   값에 따라 /ui/confirm-modal/ENABLE 또는 /ui/confirm-modal/DISABLE 조각을 받는다.
   ============================================================ */
(function () {
    'use strict';
    const KINDS = {
        enable: {
            type: 'ENABLE',
            template: '{resource} 의 활성 상태를 활성으로 바꾸시겠습니까? 다시 비활성화할 수 있습니다.',
            fallback: '이 자원의 활성 상태를 활성으로 바꾸시겠습니까? 다시 비활성화할 수 있습니다.'
        },
        disable: {
            type: 'DISABLE',
            template: '{resource} 의 활성 상태를 비활성으로 바꾸시겠습니까? 다시 활성화할 수 있습니다.',
            fallback: '이 자원의 활성 상태를 비활성으로 바꾸시겠습니까? 다시 활성화할 수 있습니다.'
        }
    };

    // 확인 창은 자원을 찾지 않으므로 주소의 resourceType · resourceId 는 형식만 맞춘다.
    function lazyUrl(kind) {
        return '/ui/confirm-modal/' + kind.type + '?resourceType=OS_IMAGE&resourceId=0';
    }

    document.addEventListener('DOMContentLoaded', function () {
        if (!window.ConfirmModal) return;
        ConfirmModal.bindFormSubmit('data-confirm-toggle', function (form) {
            const kind = KINDS[form.getAttribute('data-confirm-toggle')] || KINDS.disable;
            const message = ConfirmModal.composeMessage(form, kind.template, kind.fallback);
            ConfirmModal.openLazy(lazyUrl(kind), {
                afterInject: ({messageEl}) => {
                    if (messageEl) messageEl.textContent = message;
                    return null;
                },
                onConfirm: () => ConfirmModal.approveAndSubmit(form)
            });
        });
    });
})();
