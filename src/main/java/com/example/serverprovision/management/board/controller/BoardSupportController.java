package com.example.serverprovision.management.board.controller;

import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.management.board.service.support.BoardSupportCommandService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 메인보드 지원 승인 · 해제(S23-2-3). 셋째 칸의 '지원 상태' 행에서 보내고, 끝나면 그 보드를 고른 목록으로 돌아간다. */
@Controller
@RequestMapping("/management/board/{boardModelId}/support")
@RequiredArgsConstructor
public class BoardSupportController {

    private final BoardSupportCommandService commandService;

    @PostMapping("/approve")
    public String approve(@PathVariable Long boardModelId, RedirectAttributes redirectAttributes) {
        commandService.approve(boardModelId, CurrentActor.roles(), CurrentActor.name());
        redirectAttributes.addFlashAttribute("flashMessage", "지원으로 승인했습니다.");
        return listOf(boardModelId);
    }

    @PostMapping("/revoke")
    public String revoke(@PathVariable Long boardModelId, RedirectAttributes redirectAttributes) {
        commandService.revoke(boardModelId, CurrentActor.roles(), CurrentActor.name());
        redirectAttributes.addFlashAttribute("flashMessage", "미검증으로 되돌렸습니다.");
        return listOf(boardModelId);
    }

    private static String listOf(Long boardModelId) {
        return "redirect:/management/board?selectId=" + boardModelId;
    }
}
