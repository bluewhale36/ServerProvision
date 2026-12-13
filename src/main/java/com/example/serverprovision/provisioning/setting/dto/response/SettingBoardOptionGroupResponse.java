package com.example.serverprovision.provisioning.setting.dto.response;

import java.util.List;

/**
 * 세팅 정의서 폼의 메인보드 고르기에서 제조사 하나의 묶음. Miller 의 제조사 칸 항목 하나와 그 모델 목록이 된다.
 */
public record SettingBoardOptionGroupResponse(
        String vendor,
        List<SettingBoardOptionResponse> boards
) {
}
