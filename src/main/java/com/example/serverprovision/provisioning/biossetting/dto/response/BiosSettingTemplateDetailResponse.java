package com.example.serverprovision.provisioning.biossetting.dto.response;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 템플릿 상세. 저장한 값을 기준 펌웨어의 자료와 다시 맞춰 메뉴 경로별로 묶어 보이고, 실행 때 보낼 Redfish 요청을 함께 보인다.
 *
 * <p>{@code editBlockReason} 은 기준 펌웨어를 쓸 수 없어 수정이 막힌 사유다. 서버의 수정 가드(404)와 같은 판정이고,
 * 그때는 {@code groups} 가 비고 저장한 값이 모두 {@code stale} 로 내려가 원래 값 그대로 보인다.</p>
 *
 * @param deleteBlockReason 삭제가 막힌 사유. 막히지 않으면 null 이다. 서버의 삭제 가드(409)와 같은 판정이다
 * @param baseOrigin 기준 펌웨어 자료의 출처 표기. 자료를 열 수 없으면 null 이다
 */
public record BiosSettingTemplateDetailResponse(
        Long id,
        String name,
        String description,
        Long boardModelId,
        String boardModelName,
        BiosTemplateFirmwareResponse baseFirmware,
        String baseOrigin,
        List<CompatibleFirmware> compatibleFirmwares,
        String deleteBlockReason,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String editBlockReason,
        List<Group> groups,
        List<StaleEntry> stale,
        RedfishPreview redfish
) {

    public boolean editBlocked() {
        return editBlockReason != null;
    }

    public boolean deleteBlocked() {
        return deleteBlockReason != null;
    }

    /**
     * 호환으로 둔 펌웨어 하나.
     *
     * @param mismatched 템플릿의 값이 그 펌웨어와 맞지 않는가. 승인되지 않았거나 휴지통에 있는 펌웨어는 대 보지 않아 false 다
     */
    public record CompatibleFirmware(BiosTemplateFirmwareResponse firmware, boolean mismatched) {
    }

    /** registry MenuPath 기준 그룹(첫 등장 순서 보존). */
    public record Group(String menuPath, List<Entry> entries) {
    }

    /**
     * 재조인된 저장 속성 1건 — 라벨은 DisplayName, 값은 기본값 대비(default → stored).
     * ENUMERATION 은 표시명(valueDisplayName)으로, 원시 값은 {@code storedRaw}/{@code defaultRaw} 에 보존.
     */
    public record Entry(
            String attributeName,
            String displayName,
            String widgetKind,
            String defaultDisplay,
            String defaultRaw,
            String storedDisplay,
            String storedRaw,
            boolean resetRequired
    ) {
    }

    /**
     * 메뉴 경로별 묶음에 넣지 못한 값. 기준 펌웨어의 속성 JSON 과 어긋났거나, 기준 펌웨어를 쓸 수 없어 대 보지 못한 값이다.
     *
     * @param detail 어긋난 사유. {@code BiosStaleKind} 가 만든 문장에서 항목 이름을 뺀 부분이고, 대 보지 못한 값은 null 이다
     */
    public record StaleEntry(String attributeName, String storedRaw, String detail) {
    }

    /** 실행 시 전송될 Redfish 계획 — 저장 flat 의 무변환 투영(조회 시점 조립, 저장 안 함). */
    public record RedfishPreview(
            String method,
            String target,
            String bodyJson,
            boolean resetRequired,
            String resetTarget,
            String resetBodyJson
    ) {
    }
}
