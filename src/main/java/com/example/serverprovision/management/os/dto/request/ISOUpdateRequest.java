package com.example.serverprovision.management.os.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * ISO 수정 요청. 이름을 바꿔도 파일 이름은 바뀌지 않는다.
 */
public record ISOUpdateRequest(
		@NotBlank(message = "ISO 경로를 입력해야 합니다.")
		@Size(max = 1024, message = "ISO 경로는 1024자 이하로 입력해야 합니다.")
		String isoPath,

		@NotBlank(message = "이름을 입력해야 합니다.")
		@Size(max = 128, message = "이름은 128자 이하로 입력해야 합니다.")
		String name,

		@Size(max = 1024, message = "설명은 1024자 이하로 입력해야 합니다.")
		String description
) {

}
