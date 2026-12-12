package com.example.serverprovision.provisioning.biossetting.dto.response;

import com.example.serverprovision.provisioning.dto.response.BiosSetupPageResponse;

import java.util.List;

/**
 * 작성 편집 화면. 고른 기준 펌웨어의 자료로 만든 메뉴와, 복제일 때 원본에서 옮긴 값을 든다.
 *
 * @param baseOrigin 기준 펌웨어 자료의 출처 표기. 예: "2026-11-30 업로드"
 * @param copy       복제하는 중이면 채워 넣을 내용. 새로 작성하는 중이면 null 이다
 */
public record BiosSettingTemplateCreateViewResponse(
        Long boardModelId,
        String boardModelName,
        BiosTemplateFirmwareResponse baseFirmware,
        String baseOrigin,
        BiosSetupPageResponse bios,
        CopyPrefill copy
) {

    /**
     * 복제할 때 작성 화면에 채우는 내용. 원본의 값 가운데 새 기준 펌웨어에 맞는 것만 옮긴다.
     *
     * @param name         제안하는 이름. "원본 이름 복사본" 규칙이다
     * @param carriedCount 옮긴 값의 수
     * @param notCarried   옮기지 못한 값과 그 사유
     */
    public record CopyPrefill(Long sourceId, String sourceName, String name, String description, int carriedCount,
                              List<NotCarried> notCarried) {
    }

    /**
     * @param displayName 새 기준 펌웨어에서의 화면 이름. 그 펌웨어에 없는 항목은 null 이다
     */
    public record NotCarried(String attributeName, String displayName, String reason) {
    }
}
