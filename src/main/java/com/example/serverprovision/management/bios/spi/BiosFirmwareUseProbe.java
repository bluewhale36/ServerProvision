package com.example.serverprovision.management.bios.spi;

import java.util.Optional;

/**
 * BIOS 펌웨어가 지금 다른 작업에 쓰이고 있는지를 묻는 창구다. 쓰이는 동안에는 휴지통 이동, 승인, 자료 올리기를 막는다.
 * BIOS 자료 수집이 구현한다. 펌웨어 관리 쪽이 수집을 직접 알지 않게 여기에 둔다.
 */
public interface BiosFirmwareUseProbe {

    /** 쓰이고 있으면 막는 사유 문장, 아니면 빈 값. */
    Optional<String> inUseReason(Long biosId);

    /** 그 메인보드의 펌웨어 가운데 쓰이고 있는 것이 있으면 메인보드의 휴지통 이동을 막는 사유 문장, 아니면 빈 값. */
    Optional<String> boardInUseReason(Long boardModelId);
}
