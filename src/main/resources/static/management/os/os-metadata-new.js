/**
 * MK2 WAVE 1 — OSMetadata 신규 등록 폼의 XHR 제출.
 *
 * 흐름:
 *  - submit → fetch POST /management/os (Accept: application/json)
 *  - 200 + { redirect } → 그 URL 로 navigate
 *  - 400 + ApiErrorResponse + fieldErrors → FormError.renderResponse 로 inline 메시지
 *  - 409 → 배너에 상태별 다음 행동 안내(HF30-1 — 같은 OS 버전이 휴지통 · Deprecated 에 있으면 복구 · 해제 안내, 중복 확인 창은 없앴다)
 */
(function () {
    'use strict';
    const TAG = '[osMetadataNew]';

    document.addEventListener('DOMContentLoaded', () => {
        const form = document.getElementById('osMetadataForm');
        if (!form) return;

        const banner = form.querySelector('.n-form-banner');

        // S23-1 — 고른 OS 의 버전 규칙대로 버전 칸을 채운다. "9." 은 세부 버전을 이어 쓰고, "2025" 는 고칠 수 없게 둔다.
        const osSelect = document.getElementById('osName');
        const versionInput = document.getElementById('osVersion');
        const versionHint = document.getElementById('osVersionHint');
        const versionExample = document.getElementById('osVersionExample');
        const applyVersionRule = () => {
            const opt = osSelect.selectedOptions[0];
            const prefill = opt ? (opt.getAttribute('data-version-prefill') || '') : '';
            const locked = opt ? opt.getAttribute('data-version-locked') === 'true' : false;
            versionInput.readOnly = locked;
            if (locked) {
                versionInput.value = prefill;
                versionHint.hidden = true;
                return;
            }
            // 미리 채움은 "9." 처럼 메이저 하나이거나 "24.04." 처럼 판 이름이다(E4-1-c-2). 손대지 않은 미리 채움만 바꾼다.
            const releasePrefix = /^\d+(\.\d+)*\.$/.test(prefill);
            const untouched = !versionInput.value || /^\d+$/.test(versionInput.value) || /^\d+(\.\d+)*\.$/.test(versionInput.value);
            versionHint.hidden = !releasePrefix;
            if (releasePrefix) {
                versionExample.textContent = prefill + (prefill.split('.').length > 2 ? '1' : '0');
                if (untouched) versionInput.value = prefill;
            } else if (untouched) {
                versionInput.value = '';
            }
        };
        osSelect.addEventListener('change', applyVersionRule);
        // OS 목록의 [+ OS 버전 등록] 으로 들어오면 OS 가 미리 골라져 있다. 그 OS 의 버전 규칙도 처음부터 적용한다.
        applyVersionRule();
        const showBanner = msg => UiUtil.showBanner(banner, msg);
        const hideBanner = () => UiUtil.hideBanner(banner);

        form.addEventListener('submit', evt => {
            evt.preventDefault();
            hideBanner();
            if (window.FormError) window.FormError.clear(form);

            const body = new URLSearchParams(new FormData(form));
            fetch(form.action, {
                method: 'POST',
                headers: {'Accept': 'application/json'},
                body: body
            })
                .then(resp => resp.text().then(text => {
                    let parsed = null;
                    try {
                        parsed = text ? JSON.parse(text) : null;
                    } catch (_) { /* ignore */
                    }
                    return {status: resp.status, ok: resp.ok, body: parsed, raw: text};
                }))
                .then(({status, ok, body}) => {
                    if (ok) {
                        if (body && body.redirect) {
                            window.location.href = body.redirect;
                        } else {
                            window.location.href = '/management/os';
                        }
                        return;
                    }
                    // 400 fieldErrors
                    if (body && window.FormError) {
                        window.FormError.renderResponse(body, {root: form});
                        return;
                    }
                    showBanner((body && body.message) || '요청을 처리하지 못했습니다. 다시 시도해야 합니다.');
                })
                .catch(err => {
                    console.error(TAG, err);
                    showBanner('요청을 처리하지 못했습니다. 다시 시도해야 합니다.');
                });
        });
    });
})();
