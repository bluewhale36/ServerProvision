package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.NotFoundException;

/**
 * BIOS 자료(레지스트리와 메뉴 자료)가 없는 보드로 편집기에 들어오려 할 때 던진다 — direct GET 안전망(S23-2-1 에서 자료가 DB 로 옮겨졌다).
 * 정상 흐름은 보드 선택 화면이 같은 판정({@code BiosRegistryResolver.available})으로 카드를 disabled 해 먼저 막는다.
 * 종전에는 로더의 IO 실패({@code BiosResourceLoadException})가 500 으로 새어 서버 오류처럼 보였다(S17-3 CP5 F-1).
 */
public class BiosCatalogNotFoundException extends NotFoundException {

    public BiosCatalogNotFoundException(String boardModelName) {
        super("BIOS 자료가 갖춰지지 않은 보드입니다(" + boardModelName + "). 메인보드 관리 화면에서 레지스트리와 메뉴 자료를 올려야 합니다.");
    }
}
