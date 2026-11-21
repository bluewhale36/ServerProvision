package com.example.serverprovision.provisioning.biossetting.dto.request;

import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import org.springframework.web.multipart.MultipartFile;

/**
 * BIOS 자료 업로드 폼(S23-2-1). 검증은 서비스가 권한, 종류 · 버전 · 파일, 채집본 충돌 순서로 한다. 권한이 입력 오류보다
 * 먼저 판정돼야 해서 {@code @Valid} 로 앞당기지 않는다.
 */
public record BiosMaterialUploadRequest(BiosMaterialKind kind, String biosVersion, MultipartFile file) {
}
