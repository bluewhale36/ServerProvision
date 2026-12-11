package com.example.serverprovision.provisioning.biossetting.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * BIOS 세팅 템플릿 작성 요청. ({@code POST /provisioning/bios-setting})
 *
 * <p>{@code baseBiosId} 는 기준으로 삼을 BIOS 펌웨어다. 메인보드는 그 펌웨어의 메인보드로 정해진다.
 * {@code attributes} 는 편집 화면이 기본값에서 바꾼 것만 폼 문자열로 싣고, 검증과 타입 변환은 서버가 기준 펌웨어의 자료로 한다.</p>
 */
public record BiosSettingTemplateCreateRequest(

        @NotBlank(message = "템플릿 명칭은 필수 입력값입니다.")
        @Size(max = 128, message = "템플릿 명칭은 128자 이하여야 합니다.")
        String name,

        @Size(max = 1024, message = "설명은 1024자 이하여야 합니다.")
        String description,

        @NotNull(message = "기준 펌웨어는 필수 값입니다.")
        Long baseBiosId,

        @NotNull(message = "속성 변경분은 필수 값입니다.")
        Map<String, String> attributes
) {
}
