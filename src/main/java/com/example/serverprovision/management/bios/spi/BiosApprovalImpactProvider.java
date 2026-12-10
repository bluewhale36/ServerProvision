package com.example.serverprovision.management.bios.spi;

import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse;
import com.example.serverprovision.management.bios.dto.response.BiosRevokeDependentsResponse;
import com.example.serverprovision.management.bios.entity.BoardBIOS;

import java.util.Optional;

/**
 * BIOS 펌웨어의 승인과 승인 취소가 BIOS 세팅 템플릿, 세팅 정의서, 할당에 주는 영향을 묻는 창구다. 프로비저닝이 구현한다.
 * 펌웨어 관리 쪽이 템플릿과 정의서를 직접 알지 않게 여기에 둔다. 확인 창을 열 때만 부른다.
 */
public interface BiosApprovalImpactProvider {

    /** 승인하려는 펌웨어가 그 메인보드의 템플릿마다 맞는지. */
    BiosApprovalTemplateImpactResponse templatesFor(BoardBIOS firmware);

    /**
     * 승인을 취소하려는 펌웨어에 기대는 것.
     *
     * @param nextTarget 굽기 목표가 이 펌웨어에서 내려갈 때의 다음 목표. 목표가 바뀌지 않거나 없어지면 빈 값이다
     */
    BiosRevokeDependentsResponse dependentsOf(BoardBIOS firmware, Optional<BoardBIOS> nextTarget);
}
