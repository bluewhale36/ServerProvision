package com.example.serverprovision.provisioning.biossetting.repository;

import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;

import java.time.LocalDateTime;

/**
 * BIOS 자료 행의 요약(S23-2-1). 메인보드 목록의 자료 표와 해석의 후보 순서가 함께 쓴다. 본문(LONGTEXT · LONGBLOB)을
 * 읽지 않으려고 닫힌 projection 으로 둔다.
 */
public interface BiosMaterialSummary {

    Long getId();

    BiosVersion getBiosVersion();

    BiosMaterialOrigin getOrigin();

    LocalDateTime getCapturedAt();

    IpAddressVO getSourceBmcIp();

    String getUploadedBy();
}
