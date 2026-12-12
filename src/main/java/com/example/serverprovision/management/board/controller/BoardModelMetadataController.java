package com.example.serverprovision.management.board.controller;

import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.global.web.list.ListLinks;
import com.example.serverprovision.management.board.enums.BoardAction;
import com.example.serverprovision.management.board.dto.request.BoardModelCreateRequest;
import com.example.serverprovision.management.board.dto.request.BoardModelUpdateRequest;
import com.example.serverprovision.management.board.dto.response.BoardModelCreateResponse;
import com.example.serverprovision.management.board.dto.response.BoardModelResponse;
import com.example.serverprovision.management.board.dto.response.VendorGroupResponse;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.service.metadata.BoardModelLifecycleService;
import com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService;
import com.example.serverprovision.management.board.service.support.BoardSupportQueryService;
import com.example.serverprovision.management.common.web.ControllerValidationSupport;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A2. 메인보드 모델 메타 자원의 CRUD 진입점 — 목록 / 신규 폼 / 생성 / 수정 폼 / 수정.
 *
 * <p>R3-2 — 단일 fat {@code BoardModelController} 를 책임군으로 분할 :
 * <ul>
 *   <li>메타 CRUD : 본 컨트롤러</li>
 *   <li>상태 전이 (toggle / delete / restore / purge / deprecate / undeprecate) : {@link BoardModelLifecycleController}</li>
 *   <li>nudge confirm (proceed / replace / cancel) : {@link BoardModelNudgeController}</li>
 * </ul>
 *
 * <p>본 컨트롤러의 의존성은 {@link BoardModelMetadataService} 와, 목록 셋째 칸의 지원 상태 행을 그리는
 * {@link BoardSupportQueryService} 다. BIOS 자료는 BIOS 펌웨어 화면이 다룬다.</p>
 *
 * <p>레이어 약속 :
 * <ul>
 *   <li>뷰에는 Request / Response 만 넘긴다 (엔티티 직접 노출 금지).</li>
 *   <li>성공 시 {@code /management/board?selectId=...} 로 리다이렉트해 Miller 초기 선택을 복원한다.</li>
 *   <li>검증 실패({@code BindingResult}) 는 같은 폼 뷰로 돌아가 Thymeleaf 의 field errors 를 렌더한다.</li>
 *   <li>도메인 예외({@code NotFound}, {@code Conflict}) 는 {@link com.example.serverprovision.global.exception.WebExceptionHandler}
 *       (HTML) / {@link com.example.serverprovision.global.exception.ApiExceptionHandler} (JSON) 가 Accept 헤더에 따라 처리한다.</li>
 * </ul>
 */
@Controller
@RequestMapping("/management/board")
@RequiredArgsConstructor
public class BoardModelMetadataController {

	private final BoardModelMetadataService boardModelService;
	private final BoardSupportQueryService boardSupportQueryService;
	private final BoardModelLifecycleService lifecycleService;

	// ==== 목록 ========================================================

	@GetMapping
	public String list(
			@ModelAttribute("query") ResourceListQuery query,
			ListLinks links,
			@RequestParam(name = "selectId", required = false) Long selectId,
			// S5-4 — C1 (Vendor) 선택 보존. '삭제된 항목 포함' 토글이나 새로고침 시 동일 vendor active.
			@RequestParam(name = "selectKey", required = false) String selectKey,
			Model model
	) {
		List<VendorGroupResponse> boardGroups = boardModelService.findAllGrouped(query);   // S8-3 — 조회 조건
		model.addAttribute("boardGroups", boardGroups);
		List<Long> boardIds = boardIdsOf(boardGroups);
		model.addAttribute("boardSupports", boardSupportQueryService.forBoards(boardIds, CurrentActor.roles()));   // S23-2-3
		model.addAttribute("boardDeleteBlocks", deleteBlocksOf(boardGroups));
		model.addAttribute("editBlockReason", BoardAction.EDIT.blockReason(CurrentActor.roles()).orElse(null));
		model.addAttribute("includeDeleted", query.includeDeleted());
		model.addAttribute("links", links);   // S8-3 — 조건만 푸는 초기화 주소
		model.addAttribute("selectId", selectId);
		model.addAttribute("selectKey", selectKey);
		return "management/board/list";
	}

	// ==== 신규 등록 ===================================================

	@GetMapping("/new")
	public String newForm(Model model) {
		model.addAttribute("boardModelForm", new BoardModelCreateRequest(null, "", ""));
		model.addAttribute("vendorOptions", List.of(Vendor.values()));
		return "management/board/new";
	}

	/**
	 * MK2 WAVE 1 — XHR JSON 응답으로 통일. 메타 충돌 시 409 + NudgeRequiredResponse 가 advice 매핑으로 회신.
	 */
	@PostMapping(produces = "application/json")
	@ResponseBody
	public ResponseEntity<?> create(
			@Valid @ModelAttribute("boardModelForm") BoardModelCreateRequest request,
			BindingResult bindingResult
	) {
		if (bindingResult.hasErrors()) {
			return ResponseEntity.badRequest().body(
					ControllerValidationSupport.toValidationError(bindingResult));
		}
		Long id = boardModelService.create(request);
		return ResponseEntity.ok(new BoardModelCreateResponse(id, "/management/board?selectId=" + id));
	}

	// ==== 수정 ========================================================

	@GetMapping("/{id}/edit")
	public String editForm(@PathVariable Long id, Model model) {
		BoardModelResponse board = boardModelService.findById(id);
		model.addAttribute(
				"boardModelForm", new BoardModelUpdateRequest(
						board.modelName(),
						BoardControllerSupport.nullToEmpty(board.description())
				)
		);
		model.addAttribute("boardModelId", id);
		model.addAttribute("vendorLabel", board.vendor().getDisplayName());
		return "management/board/edit";
	}

	@PostMapping("/{id}/edit")
	public String update(
			@PathVariable Long id,
			@Valid @ModelAttribute("boardModelForm") BoardModelUpdateRequest request,
			BindingResult bindingResult,
			Model model
	) {
		// HF26 CP5 D-2 — 같은 (제조사, 모델명) 충돌은 UI 1차 차단으로 모델명 칸 오류를 그린다. 판정은 서버 가드(update)와 같은 메서드다.
		if (!bindingResult.hasFieldErrors("modelName")) {
			String conflict = boardModelService.renameConflictReason(id, request.modelName());
			if (conflict != null) {
				bindingResult.rejectValue("modelName", "duplicate", conflict);
			}
		}
		if (bindingResult.hasErrors()) {
			BoardModelResponse board = boardModelService.findById(id);
			model.addAttribute("boardModelId", id);
			model.addAttribute("vendorLabel", board.vendor().getDisplayName());
			return "management/board/edit";
		}
		boardModelService.update(id, request);
		return BoardControllerSupport.redirectToListWithSelect(id);
	}

	private static List<Long> boardIdsOf(List<VendorGroupResponse> boardGroups) {
		return boardGroups.stream().flatMap(group -> group.items().stream()).map(BoardModelResponse::id).toList();
	}

	/** 살아 있는 메인보드마다 [삭제] 를 막는 사유. 막지 않는 메인보드는 싣지 않는다. */
	private Map<Long, String> deleteBlocksOf(List<VendorGroupResponse> boardGroups) {
		Map<Long, String> blocks = new HashMap<>();
		boardGroups.stream().flatMap(group -> group.items().stream())
				.filter(board -> !board.isDeleted())
				.forEach(board -> lifecycleService.softDeleteBlockReason(board.id())
						.ifPresent(reason -> blocks.put(board.id(), reason)));
		return blocks;
	}
}
