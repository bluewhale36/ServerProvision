package com.example.serverprovision.provisioning.biossetting.service.material;

import java.time.LocalDateTime;

/**
 * 형식 검사를 지난 업로드 한 건. 본문은 저장할 꼴({@code BiosMaterialKind.storedBody})이고,
 * 항목 수는 파서가 그 본문에서 읽은 속성 수 또는 페이지 수다.
 */
public record BiosMaterialUpload(byte[] content, String fileName, int itemCount, String uploadedBy, LocalDateTime at) {

    public BiosMaterialUpload {
        content = content.clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }
}
