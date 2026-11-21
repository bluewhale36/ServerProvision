// S23-2-1 CP7 — BIOS 자료 추가: 고른 자료 종류의 확장자(.json · .xml)로 파일 고르기 창을 거른다.
// 확장자의 SSOT 는 서버 BiosMaterialKind 이고, 옵션의 data-accept 로 내려온다. 종류를 바꾸면 이미 고른 파일은 비운다.
(function () {
    const kind = document.querySelector('[data-bios-material-kind]');
    const file = document.querySelector('[data-bios-material-file]');
    if (!kind || !file) {
        return;
    }
    const sync = () => {
        const accept = kind.selectedOptions[0]?.dataset.accept || '';
        if (file.accept !== accept) {
            file.accept = accept;
            file.value = '';
        }
    };
    kind.addEventListener('change', sync);
    sync();
})();
