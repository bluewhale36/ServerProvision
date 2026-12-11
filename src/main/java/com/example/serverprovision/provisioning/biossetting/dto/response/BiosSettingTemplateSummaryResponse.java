package com.example.serverprovision.provisioning.biossetting.dto.response;

import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;

import java.time.LocalDateTime;

/**
 * 템플릿 목록의 행이자 작성과 수정의 응답. 변경 속성 수는 값에서 센다.
 */
public record BiosSettingTemplateSummaryResponse(
        Long id,
        String name,
        String description,
        Long boardModelId,
        String boardModelName,
        BiosTemplateFirmwareResponse baseFirmware,
        int attributeCount,
        boolean inUse,
        LocalDateTime updatedAt
) {

    public static BiosSettingTemplateSummaryResponse from(BiosSettingTemplate template,
                                                          BiosTemplateFirmwareResponse baseFirmware, boolean inUse) {
        return new BiosSettingTemplateSummaryResponse(
                template.getId(),
                template.getName(),
                template.getDescription(),
                template.getBoardModel().getId(),
                template.getBoardModel().getModelName(),
                baseFirmware,
                template.getValues().size(),
                inUse,
                template.getUpdatedAt());
    }
}
