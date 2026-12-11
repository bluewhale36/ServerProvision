package com.example.serverprovision.provisioning.biossetting.dto.response;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 기준 펌웨어 선택 화면. 한 메인보드의 휴지통이 아닌 BIOS 펌웨어를 순위 순으로 든다.
 *
 * @param copy 복제하는 중이면 원본 템플릿. 새로 작성하는 중이면 null 이다
 */
public record BiosTemplateFirmwareSelectResponse(
        Long boardModelId,
        String boardModelName,
        List<Option> options,
        CopySource copy
) {

    /**
     * @param blockReason 기준으로 고를 수 없는 사유. 서버의 작성 가드와 같은 문장이고 고를 수 있으면 null 이다
     * @param approvedAt  승인한 때. 승인되지 않은 펌웨어는 null 이다
     * @param currentBase 복제하는 원본 템플릿의 기준 펌웨어인가
     */
    public record Option(BiosTemplateFirmwareResponse firmware, String blockReason, LocalDateTime approvedAt,
                         boolean currentBase) {

        public boolean selectable() {
            return blockReason == null;
        }
    }

    public record CopySource(Long templateId, String templateName) {
    }

    public boolean copying() {
        return copy != null;
    }

    /** 고를 수 없는 행들의 사유를 겹치지 않게 모은 것. 화면은 표 아래에서 한 번씩만 보인다. */
    public List<String> blockReasons() {
        return options.stream().map(Option::blockReason).filter(Objects::nonNull).distinct().toList();
    }
}
