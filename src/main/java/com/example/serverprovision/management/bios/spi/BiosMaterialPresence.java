package com.example.serverprovision.management.bios.spi;

import com.example.serverprovision.management.bios.entity.BoardBIOS;

/**
 * BIOS 펌웨어가 자료 두 가지(속성 JSON, 메뉴 XML)를 모두 갖고 있는지, 그 자료를 읽을 수 있는지 알려 주는 확장점.
 * 자료는 BIOS 설정 도메인이 저장하므로 그쪽이 구현해 끼운다. 승인 전제가 이것을 본다.
 */
public interface BiosMaterialPresence {

    boolean hasBoth(Long boardBiosId);

    /** 두 자료가 있는데 편집 화면의 메뉴로 만들 수 없으면 참이다. 자료가 모자란 펌웨어는 거짓이다. */
    boolean areUnreadable(BoardBIOS bios);
}
