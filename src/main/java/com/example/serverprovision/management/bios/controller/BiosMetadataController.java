package com.example.serverprovision.management.bios.controller;

import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.global.web.list.ListLinks;
import com.example.serverprovision.management.bios.dto.request.BiosCreateRequest;
import com.example.serverprovision.management.bios.dto.request.BiosUpdateRequest;
import com.example.serverprovision.management.bios.dto.response.BiosResponse;
import com.example.serverprovision.management.bios.dto.response.BoardWithBiosListResponse;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.service.BiosFirmwareFilePolicy;
import com.example.serverprovision.management.bios.service.BiosLifecycleService;
import com.example.serverprovision.management.bios.service.BiosService;
import com.example.serverprovision.management.bios.service.approval.BiosFirmwareApprovalQueryService;
import com.example.serverprovision.management.bios.spi.BiosFirmwareCollectionStatusProvider;
import com.example.serverprovision.management.board.dto.response.BoardModelResponse;
import com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService;
import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialQueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PatchMapping;
import com.example.serverprovision.management.bios.dto.request.BiosRankRequest;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * BIOS 번들 메타데이터 (Miller 목록 / 폼 / CRUD) 진입점.
 *
 * <p>R4-1 — fat {@code BiosController} 를 기능군별 6 컨트롤러로 분리한 결과.
 * 본 컨트롤러는 Miller 목록 + 신규/수정 폼 + 메타 수정 submit 을 담당하며,
 * lifecycle / upload / nudge / integrity / browse 는 별도 컨트롤러로 분리됐다.</p>
 */
@Controller
@RequestMapping("/management/bios")
@RequiredArgsConstructor
public class BiosMetadataController {

	private final BiosService biosService;
	private final BoardModelMetadataService boardModelService;
	private final BiosFirmwareFilePolicy biosFirmwareFilePolicy;
	private final BiosFirmwareApprovalQueryService approvalQueryService;
	private final BiosMaterialQueryService materialQueryService;
	private final BiosFirmwareCollectionStatusProvider collectionStatusProvider;
	private final BiosLifecycleService biosLifecycleService;

	// ==== 목록 ========================================================

	@GetMapping
	public String list(
			@ModelAttribute("query") ResourceListQuery query,
			ListLinks links,
			@RequestParam(name = "selectId", required = false) Long selectId,
			@RequestParam(name = "selectBoardId", required = false) Long selectBoardId,
			@RequestParam(name = "selectedBoardId", required = false) Long selectedBoardId,
			Model model
	) {
		Long initialBoardId = selectBoardId != null ? selectBoardId : selectedBoardId;
		List<BoardWithBiosListResponse> boards = biosService.findAllGrouped(query);   // S8-3 — 조회 조건
		List<Long> biosIds = boards.stream().flatMap(board -> board.biosList().stream()).map(BiosResponse::id).toList();
		model.addAttribute("boards", boards);
		model.addAttribute("biosApprovals", approvalQueryService.forFirmwares(biosIds, CurrentActor.roles()));
		model.addAttribute("biosMaterials", materialQueryService.forFirmwares(biosIds, CurrentActor.roles()));
		model.addAttribute("biosCollections", collectionStatusProvider.statusOf(biosIds));
		model.addAttribute("biosDeleteBlocks", biosLifecycleService.softDeleteBlockReasons(biosIds));
		model.addAttribute("editBlockReason", BiosAction.EDIT.blockReason(CurrentActor.roles()).orElse(null));
		model.addAttribute("collectBlockReason", BiosAction.COLLECT.blockReason(CurrentActor.roles()).orElse(null));
		model.addAttribute("includeDeleted", query.includeDeleted());
		model.addAttribute("links", links);   // S8-3 — 조건만 푸는 초기화 주소
		model.addAttribute("selectId", selectId);
		model.addAttribute("selectBoardId", initialBoardId);
		return "management/bios/list";
	}

	// ==== 신규 번들 등록 ===============================================

	@GetMapping("/{boardId}/new")
	public String newForm(
			@PathVariable("boardId") Long boardId,
			// S5-5 — 외부 진입 (/new) 의 board select 가 AJAX 로 본 endpoint 를 호출.
			// X-Requested-With=XMLHttpRequest 헤더 시 fragment 만 반환, 직접 진입 시 풀 페이지.
			@RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
			Model model
	) {
		BoardModelResponse board = boardModelService.findById(boardId);
		model.addAttribute("biosForm", new BiosCreateRequest("", "", "", "", false));
		// R12-1 — vendor 별 파일 정책(금지 파일명 · 허용 확장자) SSOT 를 data 속성으로 내려
		//         JavaScript 사전 검사 · accept 속성이 같은 데이터를 쓴다.
		model.addAttribute("firmwareForbiddenNames", biosFirmwareFilePolicy.forbiddenNamesCsv(board.vendor()));
		model.addAttribute("firmwareForbiddenMessage", biosFirmwareFilePolicy.forbiddenMessage(board.vendor()));
		model.addAttribute("firmwareAllowedExtensions", biosFirmwareFilePolicy.allowedExtensionsCsv(board.vendor()));
		model.addAttribute("firmwareAcceptAttribute", biosFirmwareFilePolicy.acceptAttribute(board.vendor()));
		model.addAttribute("firmwareInvalidExtensionMessage", biosFirmwareFilePolicy.invalidExtensionMessage(board.vendor()));
		BiosControllerSupport.populateFormContext(model, boardId, null, board);
		boolean ajax = "XMLHttpRequest".equalsIgnoreCase(requestedWith);
		return ajax ? "management/bios/bios-new :: formCard" : "management/bios/bios-new";
	}

	/**
	 * S5-5 — 외부 우상단 "+ 신규 BIOS 등록" 진입점. boardId 미지정 진입에서는
	 * 메인보드 모델 선택 단계를 먼저 보여주고, 선택 시 {@code /{boardId}/new} 로 redirect 한다.
	 * 기존 {@link #newForm(Long, String, Model)} 와는 별개의 진입 경로.
	 */
	@GetMapping("/new")
	public String newFormWithoutBoard(Model model) {
		// R12-1 — 폼 카드는 board 선택 후 AJAX fragment 로 주입되므로 vendor 별 정책 속성은 그 시점에 내려간다.
		model.addAttribute("biosForm", new BiosCreateRequest("", "", "", "", false));
		model.addAttribute("boardId", null);
		model.addAttribute("contextLabel", null);
		model.addAttribute("vendorGroups", boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false)));
		return "management/bios/bios-new";
	}

	// ==== 메타 수정 ===================================================

	@GetMapping("/{boardId}/bios/{biosId}/edit")
	public String editForm(
			@PathVariable("boardId") Long boardId,
			@PathVariable("biosId") Long biosId,
			Model model
	) {
		BiosResponse bios = biosService.findBios(boardId, biosId);
		BoardModelResponse board = boardModelService.findById(boardId);
		model.addAttribute(
				"biosForm", new BiosUpdateRequest(
						bios.name(),
						bios.version(),
						BiosControllerSupport.nullToEmpty(bios.description())
				)
		);
		populateEditContext(model, bios, board);
		return "management/bios/bios-edit";
	}

	@PostMapping("/{boardId}/bios/{biosId}/edit")
	public String update(
			@PathVariable("boardId") Long boardId,
			@PathVariable("biosId") Long biosId,
			@Valid @ModelAttribute("biosForm") BiosUpdateRequest request,
			BindingResult bindingResult,
			Model model
	) {
		if (bindingResult.hasErrors()) {
			BiosResponse bios = biosService.findBios(boardId, biosId);
			BoardModelResponse board = boardModelService.findById(boardId);
			populateEditContext(model, bios, board);
			return "management/bios/bios-edit";
		}
		biosService.update(boardId, biosId, request);
		return BiosControllerSupport.redirectToListWithSelect(biosId);
	}

	/** 수정 화면이 다시 그려질 때마다 필요한 값. 승인된 펌웨어는 버전 칸을 잠그고 그 사유를 보인다. */
	private void populateEditContext(Model model, BiosResponse bios, BoardModelResponse board) {
		model.addAttribute("treeRootPath", bios.treeRootPath());
		model.addAttribute("entrypointRelativePath", bios.entrypointRelativePath());
		model.addAttribute("versionLockReason",
				approvalQueryService.versionLockReason(bios.boardId(), bios.id()).orElse(null));
		BiosControllerSupport.populateFormContext(model, bios.boardId(), bios.id(), board);
	}

	/**
	 * 버전 순서 재정렬(E2-1-a) — 목록 드래그의 저장 XHR. 순수 JSON 계약이라 전역 폼 인터셉터 밖이며
	 * (new-form.md — 페이지 전용 JS 처리), 성공은 204 로 조용히 끝난다(순서가 이미 화면에 보인다).
	 */
	@PatchMapping(path = "/{boardId}/rank", consumes = org.springframework.http.MediaType.APPLICATION_JSON_VALUE)
	@ResponseBody
	public org.springframework.http.ResponseEntity<Void> reorderRanks(
			@PathVariable Long boardId,
			@RequestBody @jakarta.validation.Valid BiosRankRequest request
	) {
		biosService.reorderVersionRanks(boardId, request.orderedIds());
		return org.springframework.http.ResponseEntity.noContent().build();
	}
}
