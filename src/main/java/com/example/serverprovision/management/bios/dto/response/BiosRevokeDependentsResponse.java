package com.example.serverprovision.management.bios.dto.response;

import com.example.serverprovision.management.bios.enums.BiosFirmwareDesignatedUse;

/**
 * 승인을 취소하려는 BIOS 펌웨어에 기대는 것.
 *
 * @param baseTemplates           이 펌웨어가 기준인 템플릿 수
 * @param compatibleTemplates     이 펌웨어를 호환으로 둔 템플릿 수
 * @param newlyBlockedTemplates   이 펌웨어는 두었지만 다음 굽기 목표는 두지 않은 템플릿 수. 굽기 목표가 내려갈 때만 센다
 * @param newlyBlockedDefinitions 그 템플릿들을 쓰는 세팅 정의서 수
 */
public record BiosRevokeDependentsResponse(int baseTemplates, int compatibleTemplates, int newlyBlockedTemplates,
                                           long newlyBlockedDefinitions, BiosFirmwareDesignatedUse designatedUse) {
}
