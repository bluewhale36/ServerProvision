/* ============================================================
   S10 — 상태 변경 폼의 전역 제출 경로.

   왜 전역인가 : 종전에는 폼마다 data-async-submit 마커를 붙여야 fetch 로 나갔고,
   붙이지 않으면 네이티브 제출이 되어 서버 거절 응답(JSON)이 그대로 화면이 됐다.
   마커를 잊는 것이 사고로 이어지는 구조였다(U3-2-b 실사고). 기본값을 뒤집어
   "가로채는 것이 기본, 네이티브가 예외" 로 바꾼다 — 잊었을 때의 결과가 안전해진다.

   가로채지 않는 두 경우 :
     1. data-native-submit — 서버가 실패 시 뷰를 다시 렌더하는 폼(BindingResult).
        fetch 로 보내면 재렌더된 HTML 을 버리게 되어 필드별 오류 표시가 사라진다.
     2. 이미 defaultPrevented — 페이지 전용 스크립트가 자기 방식으로 처리 중인 폼
        (업로드 · nudge · 생성 폼 등 XHR 흐름). 전역과 페이지 스크립트가 겹쳐 보내는 것을 막는다.

   MK4-4-4 — 위 2 는 <b>핸들러가 겹치는 것</b>을 막을 뿐, 사용자가 버튼을 두 번 누르는 것은 막지
   않았다. fetch 가 도는 동안 폼은 그대로 살아 있어 같은 요청이 두 번 나갈 수 있었다. 저장이
   멱등인 곳은 결과가 같지만, 그렇지 않은 곳(파일을 옮기는 해결 등)에서는 두 번째 요청이 이미
   바뀐 상태를 다시 건드린다. 아래 inFlight 가 그것을 막는다.

   HF78 — inFlight 는 폼 요소가 아니라 요청의 열쇠(메서드와 제출 주소)를 기억한다. 실시간 영역이
   교체되면(server-stream.js) 같은 주소의 폼이 새 요소가 되는데, 요소로 기억하던 때에는 그 새 폼이
   진행 중인 줄 몰라 버튼이 다시 눌렸다. 영역을 바꾸는 코드가 이 모듈을 불러 줄 필요는 없다.
   교체를 알리는 live:replaced 를 여기서 듣고 다시 잠근다.

   확인 modal 을 거치는 폼은 여기 오지 않는다. ConfirmModal.bindFormSubmit 이
   대상(form)에서 stopPropagation 하므로 document 까지 버블링되지 않으며,
   사용자 확인 후 ConfirmModal.approveAndSubmit 이 본 모듈의 sendAsync 를 부른다.

   HF9 — PRG 와 flash. 서버가 리다이렉트로 답하면 fetch 가 그것을 <b>fetch 안에서</b> 따라가 목적지 GET 이
   flash 를 소비해 버렸다(성공 안내가 화면에 닿지 않았다 · 2026-08-13 실측). 이제 서버(XhrRedirectFilter)가
   X-Requested-With 요청의 리다이렉트를 200 + X-Redirect-Location 으로 내리고, 여기서는 그 헤더를 보면
   브라우저 이동(location.assign)으로 끝낸다 — 이동 GET 이 flash 를 소비해 화면에 그린다. 같은 화면으로
   돌아오는 PRG 는 현재 hash 를 이어붙여 화면 내 위치(예: 활성 탭)를 유지한다.
   ============================================================ */
(function () {
    'use strict';
    const TAG = '[form-submit]';

    /** 거절 응답을 사용자에게 보이는 기본 처리. error-modal.js 가 window.AsyncSubmitResult 로 덮어쓴다. */
    const defaultResult = {
        onSuccess: () => window.location.reload(),
        onRejected: (_form, status, payload) => {
            const msg = (payload && payload.message) || '요청이 거절되었습니다.';
            if (window.ErrorModal) ErrorModal.show({message: msg, status: status});
        },
        onNetworkError: () => {
            if (window.ErrorModal) ErrorModal.show({message: '서버와 통신할 수 없습니다. 잠시 후 다시 시도해야 합니다.', status: 0});
        }
    };

    function handler() {
        return window.AsyncSubmitResult || defaultResult;
    }

    /**
     * 폼을 fetch 로 전송하고 응답을 핸들러에 위임한다. 리다이렉트 헤더가 있을 때만 페이지를 이동한다.
     * 성공(2xx)은 onSuccess, 거절은 본문을 파싱해 onRejected 로 넘긴다.
     */
    /**
     * 지금 응답을 기다리는 요청의 열쇠. 폼 요소로 기억하면 실시간 영역이 교체돼 새 요소가 된 같은 폼을 놓친다.
     * 본문은 견주지 않는다. CSRF 토큰 값이 그릴 때마다 달라 새 폼의 본문이 옛 폼과 같지 않다.
     */
    const inFlight = new Set();
    const LOCK_MARK = 'data-submit-locked';
    const SUBMIT_BUTTONS = 'button[type="submit"], button:not([type])';

    /** 폼이 보낼 요청의 메서드와 제출 주소. */
    function requestOf(form) {
        return {
            method: (form.getAttribute('method') || 'POST').toUpperCase(),
            action: form.getAttribute('action') || window.location.pathname
        };
    }

    function requestKey(form) {
        const request = requestOf(form);
        return request.method + ' ' + new URL(request.action, window.location.href).href;
    }

    /**
     * 그 요청을 보내는 문서 안의 모든 폼의 제출 버튼을 잠근다. 잠근 버튼에는 표지를 달아 풀 때 그 버튼만 푼다.
     * 원래 잠겨 있던 버튼은 건드리지 않는다. 화면마다 문구가 달라 글자는 바꾸지 않는다.
     */
    function lockSubmits(key) {
        document.querySelectorAll('form').forEach(form => {
            if (requestKey(form) !== key) return;
            form.querySelectorAll(SUBMIT_BUTTONS).forEach(button => {
                if (button.disabled) return;
                button.disabled = true;
                button.setAttribute(LOCK_MARK, key);
            });
        });
    }

    /** 지금 문서에 있는 버튼 가운데 그 요청으로 잠근 것을 푼다. 교체로 떨어져 나간 옛 버튼은 찾지 않는다. */
    function unlockSubmits(key) {
        document.querySelectorAll('[' + LOCK_MARK + ']').forEach(button => {
            if (button.getAttribute(LOCK_MARK) !== key) return;
            button.disabled = false;
            button.removeAttribute(LOCK_MARK);
        });
    }

    async function sendAsync(form) {
        // 이미 보내는 중이면 두 번째 요청을 만들지 않는다. 버튼 잠금은 눈으로 알리는 장치이고
        // 이 검사가 실제 방벽이다 — 잠금은 Enter 키 제출이나 스크립트 호출을 막지 못한다.
        const key = requestKey(form);
        if (inFlight.has(key)) return;
        inFlight.add(key);
        lockSubmits(key);
        try {
            await send(form);
        } finally {
            inFlight.delete(key);
            unlockSubmits(key);
        }
    }

    // 응답을 기다리는 사이 실시간 영역이 바뀌면 새로 그려진 폼의 버튼은 활성이다. 진행 중인 요청의 폼을 다시 잠근다.
    document.addEventListener('live:replaced', () => inFlight.forEach(lockSubmits));

    async function send(form) {
        const {method, action} = requestOf(form);
        const fd = new FormData(form);
        let url = action;
        let body = fd;
        if (method === 'GET') {
            url = action + (action.includes('?') ? '&' : '?') + new URLSearchParams(fd).toString();
            body = null;
        }
        const h = handler();
        let resp;
        try {
            resp = await fetch(url, {
                method,
                body,
                headers: {'X-Requested-With': 'XMLHttpRequest', 'Accept': 'application/json,text/html;q=0.9,*/*;q=0.5'},
                redirect: 'follow'
            });
        } catch (err) {
            h.onNetworkError(form, err);
            return;
        }
        if (resp.ok) {
            const target = redirectTarget(resp);
            if (target) {
                navigateTo(target);
                return;
            }
            h.onSuccess(form, resp);
            return;
        }
        let payload = null;
        try {
            const ct = resp.headers.get('content-type') || '';
            if (ct.includes('application/json')) payload = await resp.json();
            else if (ct.includes('text/plain')) payload = {message: (await resp.text()).slice(0, 500)};
            else {
                // HF4-1 F-3 — 비 JSON 바디(HTML 오류 페이지 등)를 사용자 메시지로 쓰지 않는다.
                // 원문 500자가 모달에 노출되던 사고가 있었다. 진단용 console 로만 남기고 일반화 문구로 fallback.
                console.warn(TAG, '비 JSON 오류 응답 (HTTP ' + resp.status + ', ' + ct + ')',
                    (await resp.text()).slice(0, 500));
            }
        } catch (_) {
            payload = null;
        }
        h.onRejected(form, resp.status, payload);
    }

    /** 서버가 XHR 용으로 바꿔 내린 리다이렉트 목적지. 같은 경로로 돌아오고 대상에 hash 가 없으면 현재 hash 를 이어붙인다. */
    const REDIRECT_HEADER = 'X-Redirect-Location';

    function redirectTarget(resp) {
        const location = resp.headers.get(REDIRECT_HEADER);
        if (!location) return null;
        const target = new URL(location, window.location.href);
        if (!target.hash && window.location.hash && target.pathname === window.location.pathname) {
            target.hash = window.location.hash;
        }
        return target;
    }

    /**
     * 목적지로 간다. 같은 문서(경로 · 쿼리 동일)로 돌아오는 PRG 는 assign 이 아니라 reload 로 — hash 만 다르거나
     * 같은 URL 로 assign 하면 브라우저가 프래그먼트 이동으로 처리해 재요청이 없고 flash 도 닿지 않는다(HF9 CP5 F-1).
     */
    function navigateTo(target) {
        const here = window.location;
        if (target.pathname === here.pathname && target.search === here.search) {
            if (target.hash !== here.hash) history.replaceState(null, '', target.href);
            here.reload();
            return;
        }
        here.assign(target.href);
    }

    /** 이 폼을 가로챌 것인가. 판정 근거는 파일 상단 주석 참조. */
    function shouldIntercept(form) {
        if ((form.getAttribute('method') || 'GET').toUpperCase() !== 'POST') return false;
        return !form.hasAttribute('data-native-submit');
    }

    document.addEventListener('submit', function (e) {
        // 페이지 전용 스크립트가 이미 처리한 폼은 건드리지 않는다(이중 제출 방지).
        if (e.defaultPrevented) return;
        const form = e.target;
        if (!(form instanceof HTMLFormElement)) return;
        if (!shouldIntercept(form)) return;
        e.preventDefault();
        sendAsync(form);
    });

    window.FormSubmit = {sendAsync, shouldIntercept, redirectTarget, navigateTo};
})();
