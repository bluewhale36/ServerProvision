package com.example.serverprovision.provisioning.biossetting.dto.response;

import java.util.List;

/**
 * BIOS 자료 추가 화면(S23-2-1 CP7). 메인보드 목록 셋째 칸의 [BIOS 자료 추가] 로 들어온다.
 *
 * @param boardLabel     화면 위 대상 표시("Gigabyte MS73-HB1")
 * @param bundleVersions 등록된 BIOS 펌웨어 버전(BIOS 버전 입력 제안)
 */
public record BiosMaterialUploadFormResponse(Long boardModelId, String boardLabel, List<String> bundleVersions) {
}
