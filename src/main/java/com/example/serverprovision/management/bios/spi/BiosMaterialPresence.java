package com.example.serverprovision.management.bios.spi;

/**
 * BIOS 펌웨어가 자료 두 가지(속성 JSON, 메뉴 XML)를 모두 갖고 있는지 알려 주는 확장점.
 * 자료는 BIOS 설정 도메인이 저장하므로 그쪽이 구현해 끼운다. 승인 전제가 이것을 본다.
 */
public interface BiosMaterialPresence {

    boolean hasBoth(Long boardBiosId);
}
