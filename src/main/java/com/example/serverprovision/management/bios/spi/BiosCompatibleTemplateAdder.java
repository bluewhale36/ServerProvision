package com.example.serverprovision.management.bios.spi;

import com.example.serverprovision.management.bios.entity.BoardBIOS;

import java.util.Collection;

/**
 * 방금 승인한 BIOS 펌웨어를 고른 BIOS 세팅 템플릿의 호환 펌웨어로 더하는 창구다. 프로비저닝이 구현한다.
 * 승인과 같은 트랜잭션에서 부른다. 하나라도 더하지 못하면 예외가 나가 승인까지 되돌려진다.
 */
public interface BiosCompatibleTemplateAdder {

    /**
     * @param approved 방금 승인한 펌웨어. 승인 서비스가 바꾼 그 엔티티를 그대로 넘긴다
     * @return 새로 더한 템플릿 수. 이미 기준이거나 호환인 템플릿은 세지 않는다
     */
    int addCompatible(BoardBIOS approved, Collection<Long> templateIds);
}
