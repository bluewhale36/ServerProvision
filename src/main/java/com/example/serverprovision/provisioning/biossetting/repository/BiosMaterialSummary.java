package com.example.serverprovision.provisioning.biossetting.repository;

import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;

import java.time.LocalDateTime;

/**
 * BIOS 자료 행의 요약. BIOS 펌웨어 목록의 자료 행이 쓴다. 본문(LONGTEXT, LONGBLOB)을 읽지 않으려고 닫힌 projection 으로 둔다.
 */
public interface BiosMaterialSummary {

    Long getId();

    Owner getBoardBios();

    BiosMaterialOrigin getOrigin();

    LocalDateTime getCapturedAt();

    IpAddressVO getSourceBmcIp();

    String getUploadedBy();

    /** 주인 펌웨어의 id 만 읽는다. */
    interface Owner {

        Long getId();
    }
}
