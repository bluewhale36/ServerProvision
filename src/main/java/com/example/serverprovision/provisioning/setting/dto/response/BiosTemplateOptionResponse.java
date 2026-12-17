package com.example.serverprovision.provisioning.setting.dto.response;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;

import java.util.List;
import java.util.stream.Stream;

/**
 * BIOS 설정 단계 폼의 BIOS 세팅 템플릿 선택지. 메인보드 정보는 폼의 보드 선택 연동(지정이면 그 보드의 1 개, 자동 감지면 보드당 1 개)에,
 * 펌웨어 목록은 고른 템플릿이 구울 BIOS 펌웨어를 기준이나 호환으로 두는지 알리는 데 쓴다.
 *
 * @param firmwareIds 템플릿이 기준이나 호환으로 둔 BIOS 펌웨어의 id. 기준이 맨 앞이다
 * @param baseVersion 기준 BIOS 펌웨어의 버전. 폼의 고른 템플릿 표가 보인다(U12)
 */
public record BiosTemplateOptionResponse(
        Long id,
        String name,
        Long boardModelId,
        String boardModelName,
        List<Long> firmwareIds,
        String baseVersion
) {

    public BiosTemplateOptionResponse {
        firmwareIds = List.copyOf(firmwareIds);
    }

    public static BiosTemplateOptionResponse from(BiosSettingTemplate template) {
        return new BiosTemplateOptionResponse(
                template.getId(), template.getName(),
                template.getBoardModel().getId(), template.getBoardModel().getModelName(),
                Stream.concat(Stream.of(template.getBaseBios()), template.getCompatibleFirmwares().stream())
                        .map(BoardBIOS::getId)
                        .toList(),
                template.getBaseBios().getVersion());
    }
}
