/* ============================================================
   FormError — JSON XHR 폼의 에러 응답을 폼 마크업에 일관 매핑.
   ─────────────────────────────────────────────────────────────
   서버 ApiErrorResponse 형식
       {
         "message"      : "사람이 읽을 메시지",
         "fieldErrors"  : [{ "field": "version", "message": "..." }]   // optional / nullable
       }
   를 받아 :
     - fieldErrors 가 있으면 data-error-field="<DTO 필드명>" 요소에 .has-error 토글 +
       .field-error-message 자식 div 를 주입
     - message 는 폼 상단 .n-form-banner 에 노출 (없으면 무시)
   alert() 사용을 모든 폼에서 제거하고 본 헬퍼를 단일 진입점으로 쓴다.
   ============================================================ */
(function (global) {
    'use strict';

    const ERROR_CLASS = 'has-error';
    const MESSAGE_CLASS = 'field-error-message';
    const BANNER_SELECTOR = '.n-form-banner';

    /**
     * 모든 .has-error / .field-error-message 흔적을 제거한다.
     * @param {HTMLElement} root - 정리 범위 (보통 form). 미지정 시 document.
     */
    function clear(root) {
        const scope = root || document;
        scope.querySelectorAll('.' + ERROR_CLASS).forEach(el => el.classList.remove(ERROR_CLASS));
        scope.querySelectorAll('.' + MESSAGE_CLASS).forEach(el => el.remove());
        scope.querySelectorAll(BANNER_SELECTOR).forEach(el => {
            el.textContent = '';
            el.hidden = true;
        });
    }

    /** 그 칸에 제출 때 붙인 오류 문장들. 묶음(.n-form-group)의 직속 문장이거나, 묶음이 없으면 칸 바로 뒤의 문장이다. */
    function messagesOf(target) {
        const group = target.closest('.n-form-group');
        if (group) return Array.from(group.querySelectorAll(':scope > .' + MESSAGE_CLASS));
        const found = [];
        for (let next = target.nextElementSibling; next && next.classList.contains(MESSAGE_CLASS); next = next.nextElementSibling) {
            found.push(next);
        }
        return found;
    }

    /**
     * 한 칸의 제출 오류를 지운다. 제출이 막힌 뒤 값을 고친 칸에 쓴다. 다른 칸의 오류와 배너는 그대로 둔다.
     * 오류 문장이 붙지 않은 붉은 표시(칸마다의 실시간 검사가 단 것)는 제출 오류가 아니므로 건드리지 않는다.
     * 칸의 단위는 묶음(.n-form-group)이다. 묶음의 표시, 그 안의 입력에 함께 단 표시, 문장을 같이 지운다.
     * 한 묶음에 이름 붙은 칸(data-error-field)이 둘 이상 오류면 문장이 어느 칸의 것인지 가를 수 없어 고친 칸의 표시만 지운다.
     * @param {HTMLElement} target - .has-error 가 붙은 요소.
     */
    function clearField(target) {
        const messages = messagesOf(target);
        if (messages.length === 0) return;
        const group = target.closest('.n-form-group');
        if (!group) {
            target.classList.remove(ERROR_CLASS);
            messages.forEach(el => el.remove());
            return;
        }
        const named = [group].concat(Array.from(group.querySelectorAll('[data-error-field]')))
            .filter(el => el.matches('[data-error-field].' + ERROR_CLASS));
        if (named.length > 1) {
            target.classList.remove(ERROR_CLASS);
            return;
        }
        group.classList.remove(ERROR_CLASS);
        group.querySelectorAll('.' + ERROR_CLASS).forEach(el => el.classList.remove(ERROR_CLASS));
        messages.forEach(el => el.remove());
    }

    /**
     * fieldErrors[] 를 마크업에 매핑한다. 매칭 안되는 필드는 banner 로 폴백.
     * @param {Array} fieldErrors - [{field, message}, ...]
     * @param {HTMLElement} root - 매핑 범위 (보통 form)
     * @returns {{overflow: Array<string>, mappedCount: number}}
     *   overflow : banner 로 폴백할 메시지. mappedCount : 인라인 매핑 성공 건수.
     */
    function applyFieldErrors(fieldErrors, root) {
        const scope = root || document;
        const overflow = [];
        let mappedCount = 0;
        for (const fe of fieldErrors || []) {
            if (!fe || !fe.field) {
                if (fe && fe.message) overflow.push(fe.message);
                continue;
            }
            const target = scope.querySelector('[data-error-field="' + UiUtil.cssEscape(fe.field) + '"]');
            if (!target) {
                // R21-2(원장 D-30) — 필드 이름(DTO 속성)을 앞에 붙이지 않는다. 내부 식별자이고(7절), 검증 문장이 이미 항목을 말한다.
                if (fe.message) overflow.push(fe.message);
                continue;
            }
            target.classList.add(ERROR_CLASS);
            // 메시지 anchor : input 이 flex / grid 컨테이너 안일 경우 input afterend 로 넣으면
            // 컨테이너 폭을 잠식한다. .n-form-group 을 stable anchor 로 사용해 항상 form-group 끝에 부착.
            const formGroup = target.closest('.n-form-group');
            const anchor = formGroup || target.parentElement || target;
            // HF9 — 같은 앵커에 여러 사유가 오면 누적한다(렌더 시작의 clear 가 이미 옛 메시지를 지웠다).
            // 종전에는 앵커의 기존 메시지를 지우고 1건만 붙여, 같은 자리로 떨어진 사유들이 서로를 덮었다(HF12 CP5 F-1).
            if (hasMessage(anchor, fe.message)) {
                mappedCount++;
                continue;
            }
            const note = document.createElement('div');
            note.className = MESSAGE_CLASS;
            note.textContent = fe.message || '';
            if (formGroup) {
                formGroup.appendChild(note);
            } else {
                target.insertAdjacentElement('afterend', note);
            }
            mappedCount++;
        }
        return {overflow: overflow, mappedCount: mappedCount};
    }

    /** 같은 앵커에 같은 문장이 이미 붙어 있는가 — 중복 위반은 1건으로 보인다. */
    function hasMessage(anchor, message) {
        return Array.prototype.some.call(
            anchor.querySelectorAll(':scope > .' + MESSAGE_CLASS),
            el => el.textContent === (message || ''));
    }

    /**
     * banner 슬롯에 message + 매핑 폴백된 overflow 를 노출한다.
     * @param {HTMLElement} root
     * @param {string} message
     * @param {Array<string>} overflow
     */
    function showBanner(root, message, overflow) {
        const scope = root || document;
        const banner = scope.querySelector(BANNER_SELECTOR);
        const lines = [];
        if (message) lines.push(message);
        for (const m of overflow || []) {
            if (m && lines.indexOf(m) === -1) lines.push(m);
        }
        // 배너 출력은 UiUtil 한 벌 — 없으면 console 만, 이을 것이 없으면 숨김.
        UiUtil.showBanner(banner, lines);
    }

    /**
     * 응답 본문을 받아 폼에 일관 렌더한다.
     * @param {Object} body - {message, fieldErrors?} 형태. null/undefined 안전.
     * @param {Object} [options] - {root: HTMLElement} 매핑 스코프.
     */
    function renderResponse(body, options) {
        const opts = options || {};
        const root = opts.root || document;
        clear(root);
        const data = body || {};
        const result = applyFieldErrors(data.fieldErrors, root);
        // 모든 fieldErrors 가 인라인 매핑에 성공했고 overflow 도 없으면 banner 의 data.message 를
        // 노출하지 않는다 (필드 직결 충돌 예외처럼 message 와 fieldErrors[0].message 가 동일한
        // 경우의 중복 표시 회피). overflow 가 있으면 message + overflow 를 banner 로.
        const bannerMessage = (result.mappedCount > 0 && result.overflow.length === 0)
            ? null
            : data.message;
        showBanner(root, bannerMessage, result.overflow);
    }

    /**
     * fetch Response → renderResponse 의 편의 진입점. body 가 JSON 이 아니면 status 를 banner 로.
     * @param {Response} response
     * @param {Object} [options]
     */
    async function renderFromResponse(response, options) {
        const opts = options || {};
        let body = null;
        try {
            body = await response.clone().json();
        } catch (_) {
            body = {message: '서버 응답을 해석할 수 없습니다.'};
        }
        renderResponse(body, opts);
        return body;
    }

    /**
     * CSS.escape 폴백 (구형 브라우저 안전망).
     */

    global.FormError = {
        clear,
        clearField,
        renderResponse,
        renderFromResponse
    };
})(window);
