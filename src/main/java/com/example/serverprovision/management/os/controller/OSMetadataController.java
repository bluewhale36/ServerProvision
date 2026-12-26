package com.example.serverprovision.management.os.controller;

import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import com.example.serverprovision.global.web.list.ListLinks;
import com.example.serverprovision.management.common.web.ControllerValidationSupport;
import com.example.serverprovision.management.os.dto.request.OSMetadataCreateRequest;
import com.example.serverprovision.management.os.dto.response.ISOResponse;
import com.example.serverprovision.management.os.dto.response.OSGroupResponse;
import com.example.serverprovision.management.os.dto.response.OsRegistrationOption;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.management.os.dto.request.OSMetadataUpdateRequest;
import com.example.serverprovision.management.os.dto.response.OSMetadataCreateResponse;
import com.example.serverprovision.management.os.dto.response.OSMetadataResponse;
import com.example.serverprovision.management.os.service.iso.IsoLifecycleService;
import com.example.serverprovision.management.os.service.metadata.OSMetadataLifecycleService;
import com.example.serverprovision.management.os.service.metadata.OSMetadataService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Objects;


/**
 * OS 메타데이터 (메타 자원) 의 lifecycle / 목록 / 폼 / fragment 진입점.
 *
 * <p>이전엔 ISO / nudge / upload / verify / extract / browse 까지 한 컨트롤러에 몰려 있었지만,
 * 호출 흐름과 의존성 기준으로 분리됨 :
 * <ul>
 *   <li>ISO 업로드 : {@link IsoUploadController}</li>
 *   <li>ISO lifecycle : {@link IsoLifecycleController}</li>
 *   <li>ISO nudge (content / intent path) : {@link IsoNudgeController}</li>
 *   <li>무결성 검증 / comps 추출 : {@link IsoJobController}</li>
 *   <li>서버 경로 탐색 : {@link com.example.serverprovision.management.common.filesystem.controller.DirectoryBrowseController} (R8-2 통합)</li>
 * </ul>
 *
 * <p>본 컨트롤러의 의존성은 {@link OSMetadataService} 단독.</p>
 *
 * <p>레이어 약속 :
 * <ul>
 *   <li>뷰에는 Request / Response 만 넘긴다 (엔티티 직접 노출 금지).</li>
 *   <li>성공 시 {@code /management/os?selectId=...} 로 리다이렉트해 Miller 초기 선택을 복원한다.</li>
 *   <li>검증 실패({@code BindingResult}) 는 같은 폼 뷰로 돌아가 Thymeleaf 의 field errors 를 렌더한다.</li>
 *   <li>도메인 예외({@code NotFound}, {@code Conflict}) 는 {@link com.example.serverprovision.global.exception.WebExceptionHandler}
 *       (HTML) / {@link com.example.serverprovision.global.exception.ApiExceptionHandler} (JSON) 가 Accept 헤더에 따라 처리한다.</li>
 * </ul>
 */
@Controller
@RequestMapping("/management/os")
@RequiredArgsConstructor
public class OSMetadataController {

	private final OSMetadataService osMetadataService;
	private final UserPurgeService userPurgeService;   // HF31
	// R1-3 — lifecycle 명령은 별도 service 가 전담. Controller 가 두 service 를 직접 의존.
	private final OSMetadataLifecycleService osMetadataLifecycleService;
	private final IsoLifecycleService isoLifecycleService;

	// ==== 목록 =========================================================

	@GetMapping
	public String list(
			@ModelAttribute("query") ResourceListQuery query,
			ListLinks links,
			@RequestParam(name = "selectId", required = false) Long selectId,
			// S5-4 — C1 (OSName) 선택 보존. '삭제된 항목 포함' 토글이나 새로고침 시 동일 그룹 active.
			@RequestParam(name = "selectKey", required = false) String selectKey,
			Model model
	) {
		// S8-3 — 조회 조건(검색 · 활성 · 사용 중단 · 삭제 포함). 모델의 includeDeleted 이름은 기존 조각이 읽으므로 남긴다.
		List<OSGroupResponse> osGroups = osMetadataService.findAllGrouped(query);
		List<OSMetadataResponse> versions = osGroups.stream().flatMap(group -> group.items().stream()).toList();
		model.addAttribute("osGroups", osGroups);
		model.addAttribute("osDeleteBlocks", osMetadataLifecycleService.softDeleteBlockReasons(
				versions.stream().map(OSMetadataResponse::id).toList()));
		model.addAttribute("isoDeleteBlocks", isoDeleteBlocksOf(versions));
		model.addAttribute("includeDeleted", query.includeDeleted());
		model.addAttribute("links", links);   // S8-3 — 조건만 푸는 초기화 주소
		model.addAttribute("selectId", selectId);
		model.addAttribute("selectKey", selectKey);
		return "management/os/list";
	}

	// ==== OS 메타데이터 신규 ==============================================

	@GetMapping("/new")
	public String newForm(
			// S23-1 — OS 목록 C2 의 [+ OS 버전 등록] 이 C1 그룹의 OS 를 넘긴다.
			@RequestParam(name = "osName", required = false) OSName osName,
			Model model
	) {
		model.addAttribute("osMetadataForm", OSMetadataCreateRequest.startingWith(osName));
		// S23-1 — 선택지는 지원 OS 상수(OSName.registrableValues)에서 나온다.
		model.addAttribute("osOptions", OsRegistrationOption.registrable());
		return "management/os/new";
	}

	/**
	 * MK2 WAVE 1 — XHR JSON 응답으로 통일. 성공 200 + redirect URL, 검증 실패 400 + fieldErrors[],
	 * 메타 충돌 시 409 + NudgeRequiredResponse 가 advice 매핑으로 회신된다. SSR redirect 분기 폐기.
	 */
	@PostMapping(produces = "application/json")
	@ResponseBody
	public ResponseEntity<?> create(
			@Valid @ModelAttribute("osMetadataForm") OSMetadataCreateRequest request,
			BindingResult bindingResult
	) {
		if (bindingResult.hasErrors()) {
			// 검증 응답 문장은 메인보드 · RAID 카드 폼과 같은 단일 소스를 쓴다(종전에는 같은 변환이 여기 복붙돼 있었다).
			return ResponseEntity.badRequest().body(ControllerValidationSupport.toValidationError(bindingResult));
		}
		Long id = osMetadataService.create(request);
		return ResponseEntity.ok(new OSMetadataCreateResponse(id, "/management/os?selectId=" + id));
	}

	// ==== OS 메타데이터 수정 ==============================================

	@GetMapping("/{id}/edit")
	public String editForm(@PathVariable Long id, Model model) {
		OSMetadataResponse metadata = osMetadataService.findById(id);
		model.addAttribute(
				"osMetadataForm", new OSMetadataUpdateRequest(
						OSControllerSupport.nullToEmpty(metadata.description())
				)
		);
		model.addAttribute("osMetadataId", id);
		model.addAttribute("osNameLabel", metadata.osName().label());   // S23-1 — 메이저까지(미지원 상수와 구분)
		model.addAttribute("osVersionLabel", metadata.osVersion());
		return "management/os/edit";
	}

	@PostMapping("/{id}/edit")
	public String update(
			@PathVariable Long id,
			@Valid @ModelAttribute("osMetadataForm") OSMetadataUpdateRequest request,
			BindingResult bindingResult,
			Model model
	) {
		if (bindingResult.hasErrors()) {
			// 검증 실패 시 다시 렌더 — osNameLabel / osVersionLabel 을 보조 속성으로 채워준다 (폼 값은 BindingResult 가 보존).
			OSMetadataResponse image = osMetadataService.findById(id);
			model.addAttribute("osMetadataId", id);
			model.addAttribute("osNameLabel", image.osName().label());
			model.addAttribute("osVersionLabel", image.osVersion());
			return "management/os/edit";
		}
		osMetadataService.update(id, request);
		return OSControllerSupport.redirectToListWithSelect(id);
	}

	// ==== OS 메타데이터 상태 전이 =========================================

	@PostMapping("/{id}/toggle")
	public String toggle(
			@PathVariable Long id,
			@RequestParam(name = "selectKey", required = false) String selectKey,
			@RequestParam(name = "includeDeleted", defaultValue = "false") boolean includeDeleted
	) {
		osMetadataLifecycleService.toggleEnabled(id);
		return OSControllerSupport.redirectToList(id, selectKey, includeDeleted);
	}

	@PostMapping("/{id}/delete")
	public String delete(
			@PathVariable Long id,
			@RequestParam(name = "selectKey", required = false) String selectKey,
			@RequestParam(name = "includeDeleted", defaultValue = "false") boolean includeDeleted
	) {
		osMetadataLifecycleService.softDelete(id);
		// row 는 살아 있고 (soft-deleted) includeDeleted=true 모드에서 다시 보임 — selectId 보존.
		// 기본 보기 (includeDeleted=false) 에서는 row 가 안 보이지만 selectId 가 stale 이라도 list 가 무시함.
		return OSControllerSupport.redirectToList(id, selectKey, includeDeleted);
	}

	@PostMapping("/{id}/restore")
	public String restore(
			@PathVariable Long id,
			@RequestParam(name = "cascade", defaultValue = "false") boolean cascade,
			@RequestParam(name = "selectKey", required = false) String selectKey,
			@RequestParam(name = "includeDeleted", defaultValue = "false") boolean includeDeleted
	) {
		osMetadataLifecycleService.restore(id, cascade);
		return OSControllerSupport.redirectToList(id, selectKey, includeDeleted);
	}

	// ==== MK2 OS 메타데이터 lifecycle =====================================

	@PostMapping("/{id}/deprecate")
	public String deprecateOs(
			@PathVariable Long id,
			@RequestParam(name = "selectKey", required = false) String selectKey,
			@RequestParam(name = "includeDeleted", defaultValue = "false") boolean includeDeleted
	) {
		osMetadataLifecycleService.deprecate(id);
		return OSControllerSupport.redirectToList(id, selectKey, includeDeleted);
	}

	@PostMapping("/{id}/undeprecate")
	public String undeprecateOs(
			@PathVariable Long id,
			@RequestParam(name = "selectKey", required = false) String selectKey,
			@RequestParam(name = "includeDeleted", defaultValue = "false") boolean includeDeleted
	) {
		osMetadataLifecycleService.undeprecate(id);
		return OSControllerSupport.redirectToList(id, selectKey, includeDeleted);
	}

	@PostMapping("/{id}/purge")
	public String purgeOs(
			@PathVariable Long id,
			@RequestParam("typedName") String typedName,
			@RequestParam(name = "selectKey", required = false) String selectKey
	) {
		// HF31 — 휴지통 화면과 같은 단일 진입점(자원명 확인 → PurgeExecutor: 휴지통 실물 정리 · 감사 기록)
		userPurgeService.purge(ResourceType.OS_IMAGE, id, typedName);
		// 영구 삭제 후 row 자체가 사라짐 → selectId 보존 의미 없음. selectKey 와 휴지통 모드는 유지.
		return OSControllerSupport.redirectToList(null, selectKey, true);
	}

	// ==== 부분 렌더 fragment ===========================================

	/**
	 * 환경·패키지 그룹 섹션만 렌더하는 Thymeleaf fragment.
	 * 추출 Job 완료 시점에 클라이언트가 fetch 해서 해당 OS 의 상세 패널 안쪽 블록만 교체한다.
	 * 전체 페이지 reload 를 피해 foreground 작업 흐름을 방해하지 않기 위한 경로.
	 */
	@GetMapping("/{osId}/env-groups-fragment")
	public String envGroupsFragment(@PathVariable("osId") Long osId, Model model) {
		model.addAttribute("os", osMetadataService.findById(osId));
		return "management/os/list :: envGroups";
	}

	/**
	 * ISO 목록 섹션만 렌더하는 Thymeleaf fragment.
	 * ISO 등록 background job 완료 시점에 클라이언트가 fetch 해서 해당 OS 상세 패널의 ISO 블록만 교체한다.
	 * 조각이 목록과 같은 ISO 와 같은 숨은 입력을 그리도록 selectKey · includeDeleted 를 목록과 같은 이름으로 받는다(HF47).
	 */
	@GetMapping("/{osId}/iso-section-fragment")
	public String isoSectionFragment(
			@PathVariable("osId") Long osId,
			@RequestParam(name = "selectKey", required = false) String selectKey,
			@RequestParam(name = "includeDeleted", defaultValue = "false") boolean includeDeleted,
			Model model
	) {
		OSMetadataResponse os = osMetadataService.findById(osId, includeDeleted);
		model.addAttribute("os", os);
		model.addAttribute("isoDeleteBlocks", isoDeleteBlocksOf(List.of(os)));
		model.addAttribute("selectKey", selectKey);
		model.addAttribute("includeDeleted", includeDeleted);
		return "management/os/list :: isoSection";
	}

	/** 그 버전들의 ISO 가운데 휴지통 이동이 막힌 것과 그 사유. 목록과 ISO 조각이 같은 이름으로 싣는다. */
	private Map<Long, String> isoDeleteBlocksOf(List<OSMetadataResponse> versions) {
		return isoLifecycleService.softDeleteBlockReasons(
				versions.stream().flatMap(version -> version.isos().stream()).map(ISOResponse::id)
						.filter(Objects::nonNull)   // 등록 중인 줄은 아직 id 가 없다
						.toList());
	}
}
