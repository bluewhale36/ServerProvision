package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.execution.vo.IpAddressVO;

import java.time.LocalDateTime;
import java.util.UUID;

/** 형식 검사를 지난 BMC 채집 한 건. 항목 수는 파서가 읽은 속성 수 또는 페이지 수이고, 받은 때의 BMC 주소와 서버를 함께 남긴다. */
public record BiosMaterialCapture(byte[] content, int itemCount, LocalDateTime capturedAt,
                                  IpAddressVO bmcIp, UUID guestServerId) {

    public BiosMaterialCapture {
        content = content.clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }
}
