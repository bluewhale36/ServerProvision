package com.example.serverprovision.management.bios.spi;

import com.example.serverprovision.management.bios.dto.response.BiosFirmwareCollectionStatusResponse;

import java.util.Collection;
import java.util.Map;

/**
 * BIOS 파일 관리의 펌웨어 칸이 보일 BIOS 자료 수집의 상태를 묻는 창구다. BIOS 자료 수집이 구현한다.
 * 펌웨어 관리 쪽이 수집을 직접 알지 않게 여기에 둔다.
 */
public interface BiosFirmwareCollectionStatusProvider {

    /** 펌웨어마다의 상태. 넘긴 펌웨어는 수집한 적이 없어도 모두 값이 있다. */
    Map<Long, BiosFirmwareCollectionStatusResponse> statusOf(Collection<Long> biosIds);
}
