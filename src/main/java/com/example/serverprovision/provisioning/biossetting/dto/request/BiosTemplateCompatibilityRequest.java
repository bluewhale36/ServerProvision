package com.example.serverprovision.provisioning.biossetting.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * 판정 미리 보기 요청. ({@code POST /provisioning/bios-setting/{id}/compatibility})
 * 수정 화면이 아직 저장하지 않은 값과 호환 목록을 그대로 보낸다. 값을 하나도 고르지 않았으면 {@code attributes} 는 비어 있다.
 */
public record BiosTemplateCompatibilityRequest(

        @NotNull(message = "속성 변경분은 필수 값입니다.")
        Map<String, String> attributes,

        @NotNull(message = "호환 펌웨어 목록은 필수 값입니다.")
        List<@NotNull(message = "호환 펌웨어 목록에 빈 값이 있습니다.") Long> compatibleBiosIds
) {
}
