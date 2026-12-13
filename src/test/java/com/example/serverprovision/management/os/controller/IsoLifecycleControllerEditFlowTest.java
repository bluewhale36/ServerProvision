package com.example.serverprovision.management.os.controller;

import com.example.serverprovision.global.lifecycle.DeleteIntentRegistry;
import com.example.serverprovision.global.lifecycle.LifecycleStage;
import com.example.serverprovision.global.marker.IntegrityStatus;
import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.management.os.dto.request.ISOUpdateRequest;
import com.example.serverprovision.management.os.dto.response.ISOResponse;
import com.example.serverprovision.management.os.dto.response.OSMetadataResponse;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.management.os.exception.ISONotFoundException;
import com.example.serverprovision.management.os.service.iso.IsoLifecycleService;
import com.example.serverprovision.management.os.service.metadata.OSMetadataService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * ISO 수정 화면의 이름 칸(MA9). 이름은 필수이고 128 자 이하이며, 바꿔도 경로는 요청 그대로 간다.
 * 서비스까지만 mocking 해 검증 실패의 폼 재렌더와 예외의 HTTP 매핑은 실제로 실행된다.
 */
@WebMvcTest(controllers = IsoLifecycleController.class)
class IsoLifecycleControllerEditFlowTest {

	@Autowired MockMvc mvc;

	@MockitoBean UserPurgeService userPurgeService;
	@MockitoBean OSMetadataService osMetadataService;
	@MockitoBean IsoLifecycleService isoLifecycleService;
	@MockitoBean DeleteIntentRegistry deleteIntentRegistry;
	@MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

	@BeforeEach
	void setUp() {
		given(osMetadataService.findById(1L)).willReturn(new OSMetadataResponse(
				1L, OSName.ROCKY_LINUX_9, "9.6", null, true, false, false, LifecycleStage.ACTIVE,
				List.of(), List.of(), List.of()));
	}

	private static ISOResponse iso(String name, String path) {
		return new ISOResponse(10L, name, path, "", true, false, false, LifecycleStage.ACTIVE, false, true,
				List.of(), 0, IntegrityStatus.NOT_VERIFIED, false, false, false, false, false, null);
	}

	@Test
	@DisplayName("GET 수정 화면 : 이름 칸에 지금 이름을 채운다")
	void editForm_prefillsName() throws Exception {
		given(osMetadataService.findISO(1L, 10L)).willReturn(iso("Rocky 9.6 설치본", "/mnt/iso/dvd.iso"));

		var result = mvc.perform(get("/management/os/1/iso/10/edit"))
				.andExpect(status().isOk())
				.andExpect(view().name("management/os/iso-edit"))
				.andReturn();

		ISOUpdateRequest form = (ISOUpdateRequest) result.getModelAndView().getModel().get("isoForm");
		assertThat(form.name()).isEqualTo("Rocky 9.6 설치본");
		assertThat(result.getResponse().getContentAsString()).contains("value=\"Rocky 9.6 설치본\"");
	}

	@Test
	@DisplayName("POST 수정 : 이름을 바꾸면 302 로 목록에 돌아가고 서비스가 새 이름과 같은 경로를 받는다")
	void update_changesName_redirects() throws Exception {
		mvc.perform(post("/management/os/1/iso/10/edit")
						.param("isoPath", "/mnt/iso/dvd.iso")
						.param("name", "새 이름")
						.param("description", ""))
				.andExpect(status().is3xxRedirection());

		ArgumentCaptor<ISOUpdateRequest> captor = ArgumentCaptor.forClass(ISOUpdateRequest.class);
		verify(osMetadataService).updateISO(eq(1L), eq(10L), captor.capture());
		assertThat(captor.getValue().name()).isEqualTo("새 이름");
		assertThat(captor.getValue().isoPath()).isEqualTo("/mnt/iso/dvd.iso");
	}

	@Test
	@DisplayName("POST 수정 : 이름을 비우면 수정 화면을 다시 그리고 name 필드 오류를 보이며 저장하지 않는다")
	void update_blankName_rerendersWithFieldError() throws Exception {
		mvc.perform(post("/management/os/1/iso/10/edit")
						.param("isoPath", "/mnt/iso/dvd.iso")
						.param("name", "   ")
						.param("description", ""))
				.andExpect(status().isOk())
				.andExpect(view().name("management/os/iso-edit"))
				.andExpect(model().attributeHasFieldErrorCode("isoForm", "name", "NotBlank"));

		verify(osMetadataService, never()).updateISO(any(), any(), any());
	}

	@Test
	@DisplayName("POST 수정 : 이름이 129 자면 name 필드 오류, 128 자는 통과한다")
	void update_nameLengthBoundary() throws Exception {
		mvc.perform(post("/management/os/1/iso/10/edit")
						.param("isoPath", "/mnt/iso/dvd.iso")
						.param("name", "가".repeat(129)))
				.andExpect(status().isOk())
				.andExpect(model().attributeHasFieldErrorCode("isoForm", "name", "Size"));

		mvc.perform(post("/management/os/1/iso/10/edit")
						.param("isoPath", "/mnt/iso/dvd.iso")
						.param("name", "가".repeat(128)))
				.andExpect(status().is3xxRedirection());
	}

	@Test
	@DisplayName("POST 수정 : name 필드를 뺀 direct POST 도 필드 오류로 거절한다(조용한 200 아님)")
	void update_missingNameParam_rejected() throws Exception {
		mvc.perform(post("/management/os/1/iso/10/edit")
						.param("isoPath", "/mnt/iso/dvd.iso"))
				.andExpect(status().isOk())
				.andExpect(model().attributeHasFieldErrorCode("isoForm", "name", "NotBlank"));

		verify(osMetadataService, never()).updateISO(any(), any(), any());
	}

	@Test
	@DisplayName("GET 수정 화면 : 다른 OS 의 ISO 를 가리키면 404")
	void editForm_isoOfOtherOs_returns404() throws Exception {
		given(osMetadataService.findISO(1L, 99L)).willThrow(new ISONotFoundException(1L, 99L));

		mvc.perform(get("/management/os/1/iso/99/edit"))
				.andExpect(status().isNotFound());
	}
}
