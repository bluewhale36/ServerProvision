package com.example.serverprovision.provisioning.biossetting.dto.response;

import java.util.List;

/**
 * 판정 미리 보기. 화면의 값과 호환 목록으로 펌웨어마다의 불일치와 차이를 낸다. 저장하지 않는다.
 *
 * @param saveBlockReasons 이대로는 저장할 수 없는 사유. 서버의 저장 가드와 같은 문장이고 비어 있으면 저장할 수 있다
 */
public record BiosTemplateCompatibilityResponse(List<Row> firmwares, List<String> saveBlockReasons) {

    /**
     * @param listed             화면의 호환 목록에 든 펌웨어인가
     * @param judged             값을 대 보았는가. 승인되지 않았거나 휴지통에 있는 펌웨어는 대 보지 않는다
     * @param firmwareOnlyItems  차이 가운데 이 펌웨어에만 있는 항목이 있는가. 화면이 안내를 한 번 붙인다
     * @param addBlockReason     호환으로 추가할 수 없는 사유. 추가할 수 있거나 이미 목록에 있으면 null 이다
     */
    public record Row(BiosTemplateFirmwareResponse firmware, boolean listed, boolean judged, List<Mismatch> mismatches,
                      List<Difference> differences, boolean firmwareOnlyItems, String addBlockReason) {
    }

    /**
     * @param displayName 기준 펌웨어에서의 화면 이름
     * @param detail      항목 이름을 뺀 사유. 예: "Disabled(허용 값: Enable, Disable)"
     */
    public record Mismatch(String attributeName, String displayName, String detail) {
    }

    /**
     * @param baseValue     기준 펌웨어 쪽의 값 표기. 있고 없음만 보는 종류는 null 이다
     * @param firmwareValue 이 펌웨어 쪽의 값 표기
     */
    public record Difference(String kindLabel, String attributeName, String displayName, String baseValue,
                             String firmwareValue) {
    }
}
