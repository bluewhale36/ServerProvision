package com.example.serverprovision.provisioning.biossetting.controller;

import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.provisioning.biossetting.dto.request.BiosMaterialUploadRequest;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialNotFoundException;
import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialCommandService;
import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * BIOS 자료 추가 화면 · 업로드 · 삭제(S23-2-1). 표는 메인보드 목록의 셋째 칸에 있고, 추가는 OS 의 ISO 추가처럼 따로 연 화면에서 한다.
 * 끝나면 그 보드를 고른 목록으로 돌아간다.
 * 자료가 BIOS 설정 도메인의 저장소라 컨트롤러도 그 도메인에 둔다. 휴지통 보드는 모든 경로에서 404 다.
 */
@Controller
@RequestMapping("/management/board/{boardModelId}")
@RequiredArgsConstructor
public class BoardBiosMaterialController {

    private final BiosMaterialQueryService queryService;
    private final BiosMaterialCommandService commandService;

    @GetMapping("/bios-materials/new")
    public String uploadForm(@PathVariable Long boardModelId, Model model) {
        model.addAttribute("form", queryService.uploadForm(boardModelId, CurrentActor.roles()));
        model.addAttribute("kinds", BiosMaterialKind.values());
        return "management/board/bios-material-new";
    }

    @PostMapping("/bios-materials")
    public String upload(@PathVariable Long boardModelId, @ModelAttribute BiosMaterialUploadRequest request,
                         RedirectAttributes redirectAttributes) {
        commandService.upload(boardModelId, request.kind(), request.biosVersion(), request.file(),
                CurrentActor.roles(), CurrentActor.name());
        redirectAttributes.addFlashAttribute("flashMessage", "BIOS " + request.kind().label() + "를 올렸습니다.");
        return listOf(boardModelId);
    }

    @PostMapping("/bios-materials/{kind}/{materialId}/delete")
    public String delete(@PathVariable Long boardModelId, @PathVariable String kind, @PathVariable Long materialId,
                         RedirectAttributes redirectAttributes) {
        BiosMaterialKind materialKind = BiosMaterialKind.fromPath(kind)
                .orElseThrow(() -> new BiosMaterialNotFoundException(boardModelId, materialId));
        commandService.delete(boardModelId, materialKind, materialId, CurrentActor.roles());
        redirectAttributes.addFlashAttribute("flashMessage", "BIOS " + materialKind.label() + "를 지웠습니다.");
        return listOf(boardModelId);
    }

    private static String listOf(Long boardModelId) {
        return "redirect:/management/board?selectId=" + boardModelId;
    }
}
