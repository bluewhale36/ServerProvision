package com.example.serverprovision.provisioning.biossetting.dto.response;

/**
 * BIOS 자료를 올리는 화면. BIOS 펌웨어 목록 셋째 칸의 [자료 올리기] 로 들어온다.
 *
 * @param firmwareLabel 화면 위 대상 표시("Gigabyte MS04-CE0 F31")
 */
public record BiosMaterialUploadFormResponse(Long boardId, Long biosId, String firmwareLabel) {
}
