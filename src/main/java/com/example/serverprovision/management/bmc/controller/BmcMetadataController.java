package com.example.serverprovision.management.bmc.controller;

import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import com.example.serverprovision.global.web.list.ListLinks;
import com.example.serverprovision.management.bmc.dto.request.BmcUpdateRequest;
import com.example.serverprovision.management.bmc.dto.response.BmcResponse;
import com.example.serverprovision.management.bmc.dto.response.BoardWithBmcListResponse;
import com.example.serverprovision.management.bmc.service.BmcLifecycleService;
import com.example.serverprovision.management.bmc.service.BmcService;
import com.example.serverprovision.management.board.dto.response.BoardModelResponse;
import com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PatchMapping;
import com.example.serverprovision.management.bmc.dto.request.BmcRankRequest;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * MA4 BMC 펌웨어 메타데이터 (목록 / 편집 폼 / 메타 수정) MVC 컨트롤러.
 *
 * <p>R5-1 분할 — 단일 {@code BmcController} 에서 조회 / 메타데이터 편집 책임을 분리.
 * lifecycle 은 {@link BmcLifecycleController}, 업로드는 {@link BmcUploadController},
 * nudge 는 {@link BmcNudgeController}, job 은 {@link BmcJobController}, browse 는 통합
 * {@link com.example.serverprovision.management.common.filesystem.controller.DirectoryBrowseController} (R8-2) 가 각각 관할한다.</p>
 */
@Controller
@RequestMapping("/management/bmc")
@RequiredArgsConstructor
public class BmcMetadataController {

	private final BmcService bmcService;
	private final BoardModelMetadataService boardModelService;
	private final BmcLifecycleService bmcLifecycleService;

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
		List<BoardWithBmcListResponse> boards = bmcService.findAllGrouped(query);   // S8-3 — 조회 조건
		model.addAttribute("boards", boards);
		model.addAttribute("bmcDeleteBlocks", bmcLifecycleService.softDeleteBlockReasons(
				boards.stream().flatMap(board -> board.bmcList().stream()).map(BmcResponse::id).toList()));
		model.addAttribute("includeDeleted", query.includeDeleted());
		model.addAttribute("links", links);   // S8-3 — 조건만 푸는 초기화 주소
		model.addAttribute("selectId", selectId);
		model.addAttribute("selectBoardId", initialBoardId);
		return "management/bmc/list";
	}

	@GetMapping("/{boardId}/bmc/{bmcId}/edit")
	public String editForm(
			@PathVariable("boardId") Long boardId,
			@PathVariable("bmcId") Long bmcId,
			Model model
	) {
		BmcResponse bmc = bmcService.findBmc(boardId, bmcId);
		BoardModelResponse board = boardModelService.findById(boardId);
		model.addAttribute(
				"bmcForm", new BmcUpdateRequest(
						bmc.name(),
						bmc.version(),
						BmcControllerSupport.nullToEmpty(bmc.description())
				)
		);
		model.addAttribute("treeRootPath", bmc.treeRootPath());
		model.addAttribute("entrypointRelativePath", bmc.entrypointRelativePath());
		BmcControllerSupport.populateFormContext(model, boardId, bmcId, board);
		return "management/bmc/bmc-edit";
	}

	@PostMapping("/{boardId}/bmc/{bmcId}/edit")
	public String update(
			@PathVariable("boardId") Long boardId,
			@PathVariable("bmcId") Long bmcId,
			@Valid @ModelAttribute("bmcForm") BmcUpdateRequest request,
			BindingResult bindingResult,
			Model model
	) {
		if (bindingResult.hasErrors()) {
			BmcResponse bmc = bmcService.findBmc(boardId, bmcId);
			BoardModelResponse board = boardModelService.findById(boardId);
			model.addAttribute("treeRootPath", bmc.treeRootPath());
			model.addAttribute("entrypointRelativePath", bmc.entrypointRelativePath());
			BmcControllerSupport.populateFormContext(model, boardId, bmcId, board);
			return "management/bmc/bmc-edit";
		}
		bmcService.update(boardId, bmcId, request);
		return BmcControllerSupport.redirectToListWithSelect(bmcId);
	}

	/**
	 * 버전 순서 재정렬(E2-1-a) — 목록 드래그의 저장 XHR. 순수 JSON 계약이라 전역 폼 인터셉터 밖이며
	 * (new-form.md — 페이지 전용 JS 처리), 성공은 204 로 조용히 끝난다(순서가 이미 화면에 보인다).
	 */
	@PatchMapping(path = "/{boardId}/rank", consumes = org.springframework.http.MediaType.APPLICATION_JSON_VALUE)
	@ResponseBody
	public org.springframework.http.ResponseEntity<Void> reorderRanks(
			@PathVariable Long boardId,
			@RequestBody @jakarta.validation.Valid BmcRankRequest request
	) {
		bmcService.reorderVersionRanks(boardId, request.orderedIds());
		return org.springframework.http.ResponseEntity.noContent().build();
	}
}
