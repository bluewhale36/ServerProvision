package com.example.serverprovision.provisioning.setting.dto.response;

import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse;
import com.example.serverprovision.provisioning.setting.enums.BiosTemplateTargetRelation;

import java.util.List;

/**
 * 정의서 폼의 BIOS 세팅 템플릿 조회 창(U12). 줄은 조건에 맞는 템플릿이고, 칩은 폼에서 고른 메인보드다.
 *
 * @param pinnedVersion 보드 하나에 지정한 BIOS 펌웨어 버전. '최신 버전' 이면 null
 */
public record BiosTemplatePickerResponse(String pinnedVersion, List<BoardChip> boards, List<Row> rows) {

    public BiosTemplatePickerResponse {
        boards = List.copyOf(boards);
        rows = List.copyOf(rows);
    }

    public record BoardChip(Long id, String name) {
    }

    /**
     * @param baseFirmware        기준 펌웨어. 템플릿 화면과 같은 조각(bios-firmware :: label)이 버전과 표지를 그린다
     * @param compatibleFirmwares 호환 펌웨어. 순위 순이고 한 줄에 하나씩 그린다
     * @param firmwareIds         기준이나 호환으로 둔 BIOS 펌웨어 id. 창의 겹침 잠금이 쓴다
     * @param blockReason         고를 수 없는 사유. 고를 수 있으면 null
     */
    public record Row(Long id, String name, Long boardModelId, String boardModelName,
                      BiosTemplateFirmwareResponse baseFirmware, List<BiosTemplateFirmwareResponse> compatibleFirmwares,
                      List<Long> firmwareIds, BiosTemplateTargetRelation relation, String blockReason) {

        public Row {
            compatibleFirmwares = List.copyOf(compatibleFirmwares);
            firmwareIds = List.copyOf(firmwareIds);
        }

        public boolean selectable() {
            return blockReason == null;
        }
    }
}
