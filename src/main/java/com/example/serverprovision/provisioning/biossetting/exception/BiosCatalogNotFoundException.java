package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.NotFoundException;

/**
 * 승인된 BIOS 펌웨어가 없는 보드로 편집 화면에 들어오려 할 때 던진다. 주소를 직접 넣었을 때의 안전망이다.
 * 정상 흐름은 보드 선택 화면이 같은 판정({@code BiosRegistryResolver.available})으로 카드를 먼저 막는다.
 */
public class BiosCatalogNotFoundException extends NotFoundException {

    public BiosCatalogNotFoundException(String boardModelName) {
        super("승인된 BIOS 펌웨어가 없는 보드입니다(" + boardModelName + "). BIOS 파일 관리 화면에서 펌웨어를 승인해야 합니다.");
    }
}
