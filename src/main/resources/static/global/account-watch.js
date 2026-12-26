/**
 * 다른 탭의 로그인으로 세션의 계정이 바뀐 것을 알아채 본문 맨 위에 알림 판을 넣는다.
 *
 * 브라우저는 세션 쿠키를 탭마다가 아니라 사이트마다 하나 둔다. 다른 탭에서 다른 계정으로 로그인하면 이 탭의 요청도 새 계정으로
 * 나가는데, 화면은 이전 계정으로 그린 그대로다. 화면을 그릴 때 받은 표식(meta session-account)과 응답 머리의 표식
 * (X-Session-Account)이 다르면 그 상태다.
 *
 * window.AccountWatch.observe(response) : 화면 스크립트가 받은 fetch 응답을 넘긴다(배경 작업 폴링이 5 초마다 부른다).
 */
(function () {
    const HEADER = 'X-Session-Account';
    const meta = document.querySelector('meta[name="session-account"]');
    const rendered = meta ? meta.content : null;
    let changed = false;
    let revealOnReturn = false;   // 숨은 동안 알아챘다. 탭이 다시 보일 때 판을 보이는 자리로 옮긴다

    // 1024 이하에서는 내비게이션이 화면 위에 붙는 머리 줄이 되어 그 아래를 덮는다. 넓은 폭에서는 옆 기둥이라 덮지 않는다.
    function topBarHeight() {
        const nav = document.querySelector('nav.n-nav');
        if (!nav) return 0;
        const rect = nav.getBoundingClientRect();
        return rect.width >= window.innerWidth - 1 ? rect.height : 0;
    }

    // 판이 통째로 보이는가. 머리 줄에 덮인 부분은 보이지 않는 것으로 친다.
    function hidden(el) {
        const rect = el.getBoundingClientRect();
        return rect.top < topBarHeight() || rect.bottom > window.innerHeight;
    }

    // 판의 원본은 내비게이션 조각의 template 에 있고, 본문 루트(내비게이션의 다음 형제)의 첫 자식으로 넣는다.
    function showNotice() {
        if (document.querySelector('[data-account-changed]')) return;
        const template = document.querySelector('template[data-account-changed-template]');
        const nav = document.querySelector('nav.n-nav');
        const root = nav ? nav.nextElementSibling : null;
        if (!template || !root) return;
        const notice = template.content.firstElementChild.cloneNode(true);
        const pushed = root.firstElementChild;
        const before = pushed ? pushed.getBoundingClientRect().top : 0;
        root.insertBefore(notice, root.firstChild);
        if (pushed) keepViewport(notice, pushed.getBoundingClientRect().top - before);
        const reload = notice.querySelector('[data-account-changed-reload]');
        // 같은 주소를 GET 으로 다시 연다. reload() 는 POST 로 그린 화면에서 이전 계정이 넣은 본문을 다시 보낸다.
        if (reload) reload.addEventListener('click', () => window.location.replace(window.location.href));
    }

    // 화면을 내려 쓰던 중에 위쪽 보이지 않는 자리로 판이 들어가면, 보던 내용이 밀린 만큼 스크롤을 되돌린다.
    // 브라우저의 스크롤 고정은 목록이 실시간으로 교체된 뒤에는 듣지 않는다. 고정이 들었으면 밀린 값이 0 이다.
    function keepViewport(notice, shift) {
        if (shift === 0 || notice.getBoundingClientRect().bottom > topBarHeight()) return;
        window.scrollBy({top: shift, behavior: 'instant'});
    }

    // 막 돌아온 탭이면 판이 보이는 자리로 한 번 옮긴다. 쓰던 중에 알아챈 경우는 화면을 움직이지 않는다.
    // 본문 루트의 위 끝을 머리 줄 바로 아래에 맞춰, 판이 화면을 처음 그렸을 때와 같은 자리에 오게 한다.
    function revealNotice() {
        const notice = document.querySelector('[data-account-changed]');
        if (!notice || !hidden(notice)) return;
        const rootTop = notice.parentElement.getBoundingClientRect().top;
        window.scrollTo({top: Math.max(0, window.scrollY + rootTop - topBarHeight())});
    }

    function observe(response, returning) {
        if (changed || rendered === null || !response || !response.headers) return;
        const current = response.headers.get(HEADER);
        if (!current || current === rendered) return;
        changed = true;
        showNotice();
        // 숨은 탭의 폴링이 먼저 알아채면 돌아올 때 옮긴다. 숨은 탭에서도 폴링은 느리게 계속 돈다.
        if (document.hidden) revealOnReturn = true;
        else if (returning === true) revealNotice();
    }

    // 브라우저는 배경 탭의 타이머를 늦춘다. 탭이 다시 보이는 순간 한 번 확인한다.
    document.addEventListener('visibilitychange', () => {
        if (document.visibilityState !== 'visible' || rendered === null) return;
        if (revealOnReturn) {
            revealOnReturn = false;
            revealNotice();
            return;
        }
        if (changed) return;
        fetch('/jobs', {headers: {'Accept': 'application/json'}})
            .then(response => observe(response, true))
            .catch(() => { /* 서버에 닿지 못한 경우는 배경 작업 폴링이 다룬다 */ });
    });

    window.AccountWatch = {observe: observe};
})();
