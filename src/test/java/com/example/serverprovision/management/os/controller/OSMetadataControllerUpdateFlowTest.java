package com.example.serverprovision.management.os.controller;

import com.example.serverprovision.global.exception.SaveFailedException;
import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.management.common.filesystem.service.DirectoryBrowseService;
import com.example.serverprovision.management.os.dto.request.OSMetadataUpdateRequest;
import com.example.serverprovision.management.os.service.OSNudgeService;
import com.example.serverprovision.management.os.service.comps.CompsExtractionLauncher;
import com.example.serverprovision.management.os.service.iso.IsoRegistrationLauncher;
import com.example.serverprovision.management.os.service.iso.IsoUploadIntentService;
import com.example.serverprovision.management.os.service.iso.IsoVerificationLauncher;
import com.example.serverprovision.management.os.service.metadata.OSMetadataService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * R1-2 — OSMetadata update endpoint 통합 테스트.
 *
 * <p>본 슬라이스 핵심 검증 : record 기반 {@code @ModelAttribute} 바인딩이 record 컴포넌트에 없는
 * form 파라미터 ({@code osVersion}) 를 silent ignore 한다. 사용자가 의도적으로 또는 우회 경로로
 * osVersion 파라미터를 POST 해도 service 까지 도달하지 않으며 description 만 반영된다.</p>
 */
@WebMvcTest(controllers = OSMetadataController.class)
class OSMetadataControllerUpdateFlowTest {

	@org.springframework.test.context.bean.override.mockito.MockitoBean
	com.example.serverprovision.global.trash.service.TypedNameVerifier typedNameVerifier;

	@Autowired MockMvc mvc;

	@MockitoBean com.example.serverprovision.management.os.service.iso.IsoLifecycleService isoLifecycleService;   // HF74
	@MockitoBean UserPurgeService userPurgeService;   // HF31 — 컨트롤러 의존성(영구 삭제 단일 진입점)
	@MockitoBean OSMetadataService osMetadataService;
    @MockitoBean com.example.serverprovision.management.os.service.metadata.OSMetadataLifecycleService osMetadataLifecycleService;
	@MockitoBean OSNudgeService osNudgeService;
	@MockitoBean CompsExtractionLauncher compsExtractionLauncher;
	@MockitoBean IsoUploadIntentService isoUploadIntentService;
	@MockitoBean IsoVerificationLauncher isoVerificationLauncher;
	@MockitoBean IsoRegistrationLauncher isoRegistrationLauncher;
	@MockitoBean DirectoryBrowseService directoryBrowseService;
	@MockitoBean com.example.serverprovision.global.lifecycle.DeleteIntentRegistry deleteIntentRegistry;
	@MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

	@Test
	@DisplayName("update : osVersion 파라미터를 강제 주입해도 record 바인딩이 silent ignore → service 는 description 만 받는다 (R1-2)")
	void update_silentIgnoresOsVersionFormParameter() throws Exception {
		// when : 사용자가 osVersion 까지 form 에 끼워 POST
		mvc.perform(post("/management/os/1/edit")
						.param("osVersion", "9.99")          // 의도적 / 우회 주입
						.param("description", "새 설명"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrlPattern("/management/os**"));

		// then : service.update() 가 받은 request 에 description 만 반영, record 컴포넌트에 osVersion 자체가 부재
		ArgumentCaptor<OSMetadataUpdateRequest> captor = ArgumentCaptor.forClass(OSMetadataUpdateRequest.class);
		verify(osMetadataService).update(eq(1L), captor.capture());
		assertThat(captor.getValue().description()).isEqualTo("새 설명");
	}

	// ==== HF4-2 — 길이 계약 (@Size) ====================================

	@Test
	@DisplayName("HF4-2 create (JSON) : description 1,025자 → 400 + fieldErrors[description] + 한국어 메시지 (F-6)")
	void create_descriptionOverLimit_returns400WithFieldError() throws Exception {
		mvc.perform(post("/management/os")
						.param("osName", "ROCKY_LINUX_9")
						.param("osVersion", "9.6")
						.param("description", "가".repeat(1025)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[0].field").value("description"))
				.andExpect(jsonPath("$.fieldErrors[0].message").value("설명은 1024자 이하로 입력해야 합니다."));

		verify(osMetadataService, never()).create(any());
	}

	// ==== HF30-1 — 같은 OS 버전 등록 409 (세 상태) ==========================

	private static com.example.serverprovision.management.os.entity.OSMetadata existingOs(boolean deprecated, boolean deleted) {
		return com.example.serverprovision.management.os.entity.OSMetadata.builder()
				.id(7L).osName(com.example.serverprovision.management.os.enums.OSName.ROCKY_LINUX_9).osVersion("9.6")
				.isEnabled(true).isDeprecated(deprecated).isDeleted(deleted).build();
	}

	private org.springframework.test.web.servlet.ResultActions postCreateRocky96() throws Exception {
		return mvc.perform(post("/management/os")
				.accept(org.springframework.http.MediaType.APPLICATION_JSON)
				.param("osName", "ROCKY_LINUX_9")
				.param("osVersion", "9.6"));
	}

	@Test
	@DisplayName("HF30-1 create (JSON) : 활성 OS 버전과 같음 → 409 + '이미 등록된 OS 버전입니다'")
	void create_sameAsActive_returns409() throws Exception {
		org.mockito.BDDMockito.willThrow(com.example.serverprovision.management.os.exception.DuplicateOSMetadataException
				.againstRegistration(existingOs(false, false))).given(osMetadataService).create(any());

		postCreateRocky96()
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("이미 등록된 OS 버전입니다. Rocky Linux 9.6"));
	}

	@Test
	@DisplayName("HF75 create (JSON) : 중복이 아닌 저장 실패 → 500 + 저장하지 못했다는 문장")
	void create_saveFailed_returns500() throws Exception {
		org.mockito.BDDMockito.willThrow(new SaveFailedException("저장하지 못했습니다.", null)).given(osMetadataService).create(any());

		postCreateRocky96()
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.message").value("저장하지 못했습니다. 다시 시도해도 같으면 관리자가 시스템 로그를 확인해야 합니다."));
	}

	@Test
	@DisplayName("HF30-1 create (JSON) : Deprecated OS 버전과 같음 → 409 + Deprecated 해제 안내 (종전: 창의 [그래도 등록] 이 항상 실패)")
	void create_sameAsDeprecated_returns409WithUndeprecateGuidance() throws Exception {
		org.mockito.BDDMockito.willThrow(com.example.serverprovision.management.os.exception.DuplicateOSMetadataException
				.againstRegistration(existingOs(true, false))).given(osMetadataService).create(any());

		postCreateRocky96()
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(
						"사용 중단 권고 상태인 같은 OS 버전이 있습니다(Rocky Linux 9.6). 목록에서 사용 중단 권고를 해제해야 합니다."));
	}

	@Test
	@DisplayName("HF30-1 create (JSON) : 휴지통 OS 버전과 같음 → 409 + 복구 · 영구 삭제 안내")
	void create_sameAsTrashed_returns409WithRestoreGuidance() throws Exception {
		org.mockito.BDDMockito.willThrow(com.example.serverprovision.management.os.exception.DuplicateOSMetadataException
				.againstRegistration(existingOs(false, true))).given(osMetadataService).create(any());

		postCreateRocky96()
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(
						"휴지통에 같은 OS 버전이 있습니다(Rocky Linux 9.6). 휴지통에서 복구하거나 영구 삭제한 뒤 등록해야 합니다."));
	}

	@Test
	@DisplayName("HF4-2 update (SSR) : description 1,025자 → edit 뷰 재렌더 + description 필드 오류 (n-error 슬롯 표시 경로)")
	void update_descriptionOverLimit_rerendersWithFieldError() throws Exception {
		// SSR 재렌더 분기가 보조 라벨(osNameLabel/osVersionLabel)을 다시 채우기 위해 findById 를 호출한다.
		given(osMetadataService.findById(1L)).willReturn(
				new com.example.serverprovision.management.os.dto.response.OSMetadataResponse(
						1L, com.example.serverprovision.management.os.enums.OSName.ROCKY_LINUX_9, "9.6", null,
						true, false, false, com.example.serverprovision.global.lifecycle.LifecycleStage.ACTIVE,
						java.util.List.of(), java.util.List.of(), java.util.List.of()));

		mvc.perform(post("/management/os/1/edit")
						.param("description", "가".repeat(1025)))
				.andExpect(status().isOk())
				.andExpect(view().name("management/os/edit"))
				.andExpect(model().attributeHasFieldErrors("osMetadataForm", "description"));

		verify(osMetadataService, never()).update(eq(1L), any());
	}

	@Test
	@DisplayName("HF4-2 update (SSR) : description 정확히 1,024자 → 302 redirect (경계값)")
	void update_descriptionAtLimit_passes() throws Exception {
		mvc.perform(post("/management/os/1/edit")
						.param("description", "가".repeat(1024)))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrlPattern("/management/os**"));
	}

	// ==== S23-1 — OS 카탈로그(배포판과 메이저 상수) =========================================

	@Test
	@DisplayName("S23-1 create (JSON) : 미지원 상수(CENTOS) 직접 POST → 400 + fieldErrors[osName] · 서비스 미호출")
	void create_legacyOsName_returns400() throws Exception {
		mvc.perform(post("/management/os")
						.param("osName", "CENTOS")
						.param("osVersion", "7.9"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[?(@.field == 'osName')].message").value("지원하지 않는 OS 입니다."));
		verify(osMetadataService, never()).create(any());
	}

	@Test
	@DisplayName("S23-1 create (JSON) : Rocky Linux 9 에 버전 10.0 → 400 + fieldErrors[osVersionAccepted]")
	void create_rockyVersionOutsideMajor_returns400() throws Exception {
		mvc.perform(post("/management/os")
						.param("osName", "ROCKY_LINUX_9")
						.param("osVersion", "10.0"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[?(@.field == 'osVersionAccepted')].message").value("OS 버전은 미리 채운 값 뒤에 세부 버전 숫자까지 입력해야 합니다."));
		verify(osMetadataService, never()).create(any());
	}

	@Test
	@DisplayName("HF60 create (JSON) : 미리 채운 값 그대로인 버전(24.04. 과 9.) → 400 + fieldErrors[osVersionAccepted]")
	void create_prefilledVersionUntouched_returns400() throws Exception {
		mvc.perform(post("/management/os")
						.param("osName", "UBUNTU_24_04")
						.param("osVersion", "24.04."))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[?(@.field == 'osVersionAccepted')].message").value("OS 버전은 미리 채운 값 뒤에 세부 버전 숫자까지 입력해야 합니다."));
		mvc.perform(post("/management/os")
						.param("osName", "ROCKY_LINUX_9")
						.param("osVersion", "9."))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[?(@.field == 'osVersionAccepted')]").exists());
		verify(osMetadataService, never()).create(any());
	}

	@Test
	@DisplayName("S23-1 create (JSON) : Windows Server 2025 에 버전 2022 → 400 + fieldErrors[osVersionAccepted]")
	void create_windowsVersionNot2025_returns400() throws Exception {
		mvc.perform(post("/management/os")
						.param("osName", "WINDOWS_SERVER_2025")
						.param("osVersion", "2022"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[?(@.field == 'osVersionAccepted')]").exists());
		verify(osMetadataService, never()).create(any());
	}

	@Test
	@DisplayName("S23-1 create (JSON) : 없는 상수(ROCKY_LINUX_11) 직접 POST → 400(바인딩 실패) · 서비스 미호출")
	void create_unknownOsName_returns400() throws Exception {
		mvc.perform(post("/management/os")
						.param("osName", "ROCKY_LINUX_11")
						.param("osVersion", "11.0"))
				.andExpect(status().isBadRequest());
		verify(osMetadataService, never()).create(any());
	}

	@Test
	@DisplayName("S23-1 create (JSON) : RHEL 10 + 10.0 → 200 + redirect. 옛 rhelRelease 파라미터는 무시한다")
	void create_rhel10_returns200() throws Exception {
		org.mockito.BDDMockito.given(osMetadataService.create(any())).willReturn(5L);
		mvc.perform(post("/management/os")
						.param("osName", "RHEL_10").param("rhelRelease", "ROCKY_10")
						.param("osVersion", "10.0"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.redirect").value("/management/os?selectId=5"));
	}

	@Test
	@DisplayName("S23-1 GET /new : 지원 상수가 한 줄씩 보이고(Rocky 8 · 9 · 10, RHEL, Windows Server 2025), 미지원 상수는 없다")
	void newForm_rendersCatalog() throws Exception {
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/management/os/new"))
				.andExpect(status().isOk())
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("value=\"ROCKY_LINUX_9\"")))
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("Red Hat Enterprise Linux 10")))
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("data-version-prefill=\"8.\"")))
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("data-version-locked=\"true\"")))
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("value=\"CENTOS\""))));
	}

	@Test
	@DisplayName("S23-1 GET /new?osName= : OS 목록에서 넘어온 지원 OS 는 미리 골라지고, 미지원 OS 는 고르지 않는다")
	void newForm_preselectsRequestedOs() throws Exception {
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/management/os/new").param("osName", "ROCKY_LINUX_9"))
				.andExpect(status().isOk())
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("selected=\"selected\">Rocky Linux 9</option>")));
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/management/os/new").param("osName", "CENTOS"))
				.andExpect(status().isOk())
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("selected=\"selected\""))));
	}

	@Test
	@DisplayName("S23-1 GET /new?osName=없는값 : 화면이 만들지 않는 주소라 400")
	void newForm_unknownOsName_returns400() throws Exception {
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/management/os/new").param("osName", "NOT_AN_OS"))
				.andExpect(status().isBadRequest());
	}
}
