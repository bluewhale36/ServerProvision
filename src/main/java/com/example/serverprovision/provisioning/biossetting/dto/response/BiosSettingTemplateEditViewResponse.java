package com.example.serverprovision.provisioning.biossetting.dto.response;

import com.example.serverprovision.provisioning.dto.response.BiosSetupPageResponse;

import java.util.List;

/**
 * 수정 편집 화면. 작성과 같은 화면에 템플릿의 이름, 설명, 저장한 값을 채우고 기준 펌웨어와 호환 펌웨어를 함께 든다.
 *
 * @param baseOrigin        기준 펌웨어 자료의 출처 표기
 * @param compatibleBiosIds 지금 호환으로 둔 펌웨어. 화면은 이 목록에서 시작해 판정 미리 보기를 묻는다
 * @param version           화면을 열 때의 템플릿 버전. 저장 요청에 그대로 싣는다
 */
public record BiosSettingTemplateEditViewResponse(
        Long id,
        String name,
        String description,
        Long boardModelId,
        String boardModelName,
        BiosTemplateFirmwareResponse baseFirmware,
        String baseOrigin,
        List<Long> compatibleBiosIds,
        Long version,
        BiosSetupPageResponse bios
) {
}
