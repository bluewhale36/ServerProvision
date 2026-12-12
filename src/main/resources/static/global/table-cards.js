// R21-1 — 640 이하에서 목록 표(table.n-table)는 행마다 카드로 선다(style.css 휴대폰 절). 카드의 칸마다 붙는 이름표는 머리 칸 글자다.
// 그 글자를 각 칸의 data-label 로 옮긴다. 머리 칸이 정본이라 템플릿에 같은 글자를 두 번 쓰지 않는다.
// 여러 열을 잇는 칸(빈 상태 안내 같은 줄)은 이름표를 비운다. 실시간 갱신으로 새로 그려진 표도 다시 단다.
// R21-2 — 열 이름은 thead 의 마지막 줄에서 읽는다(표 제목은 caption 이지만 두 줄 머리가 남아도 이름표가 어긋나지 않게).
// 고르기 창 목록은 머리 칸에 카드 압축 역할(data-card)을 달고, 그 역할을 같은 열의 칸으로 옮긴다. '-' 이거나 빈 칸에는
// data-empty 를 달아 카드의 배지 줄과 보조 줄에서 숨긴다.
(function (root) {
    function headCells(table) {
        var rows = table.tHead && table.tHead.rows;
        if (!rows || !rows.length) return null;
        var cells = [];
        Array.prototype.forEach.call(rows[rows.length - 1].cells, function (th) {
            for (var i = 0; i < (th.colSpan || 1); i++) cells.push(th);
        });
        return cells;
    }

    function text(el) {
        return el.textContent.replace(/\s+/g, ' ').trim();
    }

    function labelCell(cell, th) {
        if (!cell.hasAttribute('data-label')) cell.setAttribute('data-label', th ? text(th) : '');
        var role = th && th.getAttribute('data-card');
        if (role && !cell.hasAttribute('data-card')) cell.setAttribute('data-card', role);
        var value = text(cell);
        if (role && (value === '' || value === '-')) cell.setAttribute('data-empty', '');
    }

    function labelTable(table) {
        var heads = headCells(table);
        if (!heads) return;
        Array.prototype.forEach.call(table.tBodies, function (body) {
            Array.prototype.forEach.call(body.rows, function (row) {
                var col = 0;
                Array.prototype.forEach.call(row.cells, function (cell) {
                    var span = cell.colSpan || 1;
                    labelCell(cell, span > 1 ? null : heads[col]);
                    col += span;
                });
            });
        });
    }

    function label(scope) {
        (scope || document).querySelectorAll('table.n-table').forEach(labelTable);
    }

    root.TableCards = { label: label };
    if (typeof document !== 'undefined') {
        document.addEventListener('DOMContentLoaded', function () {
            label(document);
            var queued = false;
            new MutationObserver(function () {
                if (queued) return;
                queued = true;
                requestAnimationFrame(function () { queued = false; label(document); });
            }).observe(document.body, { childList: true, subtree: true });
        });
    }
})(window);
