package com.example.serverprovision.management.bios.controller;

import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.management.bios.dto.request.BiosApprovalTemplatePickerRequest;
import com.example.serverprovision.management.bios.service.approval.BiosApprovalConfirmQueryService;
import com.example.serverprovision.management.bios.service.approval.BiosFirmwareApprovalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * BIOS 펌웨어의 승인과 승인 취소. 셋째 칸의 '승인 상태' 행에서 보내고, 끝나면 그 펌웨어를 고른 목록으로 돌아간다.
 * 두 조작 모두 확인 창을 거친다. 창의 조각은 누를 때 받아 가며, 그때 템플릿과 정의서에 주는 영향을 계산한다.
 */
@Controller
@RequestMapping("/management/bios/{boardId}/bios/{biosId}/approval")
@RequiredArgsConstructor
public class BiosApprovalController {

    private static final String CONFIRM_FRAGMENT = "fragments/management/bios/approval-confirm :: ";

    private final BiosFirmwareApprovalService approvalService;
    private final BiosApprovalConfirmQueryService confirmQueryService;

    /** 승인 창의 조각. 창을 열 때와 창 안에서 템플릿을 다시 검색할 때 같은 조각을 받는다. */
    @GetMapping("/approve/confirm")
    public String approveConfirm(@PathVariable Long boardId, @PathVariable Long biosId,
                                 @ModelAttribute BiosApprovalTemplatePickerRequest request, Model model) {
        model.addAttribute("confirm", confirmQueryService.approveConfirm(boardId, biosId, request, CurrentActor.roles()));
        model.addAttribute("pickerQuery", request);
        return CONFIRM_FRAGMENT + "approve";
    }

    @GetMapping("/revoke/confirm")
    public String revokeConfirm(@PathVariable Long boardId, @PathVariable Long biosId, Model model) {
        model.addAttribute("confirm", confirmQueryService.revokeConfirm(boardId, biosId, CurrentActor.roles()));
        return CONFIRM_FRAGMENT + "revoke";
    }

    /**
     * @param templateIds 승인 창에서 고른 BIOS 세팅 템플릿. 이 펌웨어를 호환 펌웨어로 더한다. 없으면 승인만 한다
     */
    @PostMapping("/approve")
    public String approve(@PathVariable Long boardId, @PathVariable Long biosId,
                          @RequestParam(name = "templateIds", required = false) List<Long> templateIds,
                          RedirectAttributes redirectAttributes) {
        int added = approvalService.approve(boardId, biosId, templateIds == null ? List.of() : templateIds,
                CurrentActor.roles(), CurrentActor.name());
        redirectAttributes.addFlashAttribute("flashMessage", approvedMessage(added));
        return BiosControllerSupport.redirectToListWithSelect(biosId);
    }

    @PostMapping("/revoke")
    public String revoke(@PathVariable Long boardId, @PathVariable Long biosId, RedirectAttributes redirectAttributes) {
        approvalService.revoke(boardId, biosId, CurrentActor.roles(), CurrentActor.name());
        redirectAttributes.addFlashAttribute("flashMessage", "승인을 취소했습니다.");
        return BiosControllerSupport.redirectToListWithSelect(biosId);
    }

    private static String approvedMessage(int addedTemplates) {
        return addedTemplates == 0
                ? "승인했습니다."
                : "승인했습니다. BIOS 세팅 템플릿 " + addedTemplates + "개에 호환 펌웨어로 추가했습니다.";
    }
}
