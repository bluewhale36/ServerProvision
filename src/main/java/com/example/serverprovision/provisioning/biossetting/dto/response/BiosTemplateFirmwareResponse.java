package com.example.serverprovision.provisioning.biossetting.dto.response;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBadge;

import java.util.Arrays;
import java.util.List;

/**
 * 템플릿 화면에 보이는 BIOS 펌웨어 하나. 버전과 그 곁의 표지를 든다.
 * 표지는 서버가 정하고, 서버 렌더 조각과 편집 화면 스크립트가 같은 목록을 그린다.
 */
public record BiosTemplateFirmwareResponse(Long biosId, String version, List<Badge> badges) {

    /** 표지 하나. 문구와 배지 클래스. */
    public record Badge(String label, String cssClass) {
    }

    /**
     * @param flashTarget 그 펌웨어가 메인보드의 굽기 목표인가. '최신' 표지를 붙인다
     */
    public static BiosTemplateFirmwareResponse of(BoardBIOS firmware, boolean flashTarget) {
        List<Badge> badges = Arrays.stream(BiosTemplateFirmwareBadge.values())
                .filter(badge -> badge.appliesTo(firmware, flashTarget))
                .map(badge -> new Badge(badge.label(), badge.cssClass()))
                .toList();
        return new BiosTemplateFirmwareResponse(firmware.getId(), firmware.getVersion(), badges);
    }
}
