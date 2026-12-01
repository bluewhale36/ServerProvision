package com.example.serverprovision.management.bios.controller;

import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.management.bios.service.approval.BiosFirmwareApprovalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** BIOS 펌웨어의 승인과 승인 취소. 셋째 칸의 '승인 상태' 행에서 보내고, 끝나면 그 펌웨어를 고른 목록으로 돌아간다. */
@Controller
@RequestMapping("/management/bios/{boardId}/bios/{biosId}/approval")
@RequiredArgsConstructor
public class BiosApprovalController {

    private final BiosFirmwareApprovalService approvalService;

    @PostMapping("/approve")
    public String approve(@PathVariable Long boardId, @PathVariable Long biosId, RedirectAttributes redirectAttributes) {
        approvalService.approve(boardId, biosId, CurrentActor.roles(), CurrentActor.name());
        redirectAttributes.addFlashAttribute("flashMessage", "승인했습니다.");
        return BiosControllerSupport.redirectToListWithSelect(biosId);
    }

    @PostMapping("/revoke")
    public String revoke(@PathVariable Long boardId, @PathVariable Long biosId, RedirectAttributes redirectAttributes) {
        approvalService.revoke(boardId, biosId, CurrentActor.roles(), CurrentActor.name());
        redirectAttributes.addFlashAttribute("flashMessage", "승인을 취소했습니다.");
        return BiosControllerSupport.redirectToListWithSelect(biosId);
    }
}
