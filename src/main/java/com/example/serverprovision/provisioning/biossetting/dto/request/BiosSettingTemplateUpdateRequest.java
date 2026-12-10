package com.example.serverprovision.provisioning.biossetting.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * BIOS 세팅 템플릿 수정 요청. ({@code PUT /provisioning/bios-setting/{id}})
 *
 * <p>메인보드와 기준 펌웨어는 계약에 없다. 작성 뒤에는 바뀌지 않는다. {@code attributes} 와 {@code compatibleBiosIds} 는
 * 통째로 바꿔 쓴다. 편집 화면은 값과 호환 펌웨어 목록을 한 번에 보낸다. {@code version} 은 화면을 열 때의 템플릿 버전이고,
 * 그 사이 템플릿이 바뀌었으면 저장을 거절한다.</p>
 */
public record BiosSettingTemplateUpdateRequest(

        @NotBlank(message = "템플릿 명칭은 필수 입력값입니다.")
        @Size(max = 128, message = "템플릿 명칭은 128자 이하여야 합니다.")
        String name,

        @Size(max = 1024, message = "설명은 1024자 이하여야 합니다.")
        String description,

        @NotNull(message = "속성 변경분은 필수 값입니다.")
        Map<String, String> attributes,

        @NotNull(message = "호환 펌웨어 목록은 필수 값입니다.")
        List<@NotNull(message = "호환 펌웨어 목록에 빈 값이 있습니다.") Long> compatibleBiosIds,

        @NotNull(message = "화면을 다시 열어야 합니다.")
        Long version
) {
}
