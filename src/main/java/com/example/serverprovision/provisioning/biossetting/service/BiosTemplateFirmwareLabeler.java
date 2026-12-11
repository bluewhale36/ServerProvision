package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.BoardBiosCatalog;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosTemplateFirmwareResponse;

import java.util.List;

/**
 * 한 메인보드의 BIOS 펌웨어에 화면 표지를 붙인다. '최신' 은 그 메인보드의 굽기 목표이고,
 * BIOS 파일 관리 화면과 같은 술어({@link BoardBiosCatalog#latestUsable})로 정한다.
 */
final class BiosTemplateFirmwareLabeler {

    private final Long flashTargetId;

    private BiosTemplateFirmwareLabeler(Long flashTargetId) {
        this.flashTargetId = flashTargetId;
    }

    /**
     * @param liveRankOrdered 그 메인보드의 휴지통이 아닌 펌웨어, 순위 순
     */
    static BiosTemplateFirmwareLabeler of(List<BoardBIOS> liveRankOrdered) {
        return new BiosTemplateFirmwareLabeler(
                BoardBiosCatalog.latestUsable(liveRankOrdered).map(BoardBIOS::getId).orElse(null));
    }

    BiosTemplateFirmwareResponse label(BoardBIOS firmware) {
        return BiosTemplateFirmwareResponse.of(firmware, firmware.getId().equals(flashTargetId));
    }
}
