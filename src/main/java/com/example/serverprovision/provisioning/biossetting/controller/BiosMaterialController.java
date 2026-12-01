package com.example.serverprovision.provisioning.biossetting.controller;

import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.management.bios.controller.BiosControllerSupport;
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
 * BIOS 자료를 손으로 올리는 화면과 올리기, 지우기. 자료 행은 BIOS 펌웨어 목록의 셋째 칸에 있고, 올리기는 따로 연 화면에서 한다.
 * 끝나면 그 펌웨어를 고른 목록으로 돌아간다. 자료가 BIOS 설정 도메인의 저장소라 컨트롤러도 그 도메인에 둔다.
 */
@Controller
@RequestMapping("/management/bios/{boardId}/bios/{biosId}/materials")
@RequiredArgsConstructor
public class BiosMaterialController {

    private final BiosMaterialQueryService queryService;
    private final BiosMaterialCommandService commandService;

    @GetMapping("/new")
    public String uploadForm(@PathVariable Long boardId, @PathVariable Long biosId, Model model) {
        model.addAttribute("form", queryService.uploadForm(boardId, biosId, CurrentActor.roles()));
        model.addAttribute("kinds", BiosMaterialKind.values());
        return "management/bios/bios-material-new";
    }

    @PostMapping
    public String upload(@PathVariable Long boardId, @PathVariable Long biosId,
                         @ModelAttribute BiosMaterialUploadRequest request, RedirectAttributes redirectAttributes) {
        commandService.upload(boardId, biosId, request.kind(), request.file(), CurrentActor.roles(), CurrentActor.name());
        redirectAttributes.addFlashAttribute("flashMessage", request.kind().uploadedMessage());
        return BiosControllerSupport.redirectToListWithSelect(biosId);
    }

    @PostMapping("/{kind}/delete")
    public String delete(@PathVariable Long boardId, @PathVariable Long biosId, @PathVariable String kind,
                         RedirectAttributes redirectAttributes) {
        BiosMaterialKind materialKind = BiosMaterialKind.fromPath(kind).orElseThrow(BiosMaterialNotFoundException::new);
        commandService.delete(boardId, biosId, materialKind, CurrentActor.roles());
        redirectAttributes.addFlashAttribute("flashMessage", materialKind.deletedMessage());
        return BiosControllerSupport.redirectToListWithSelect(biosId);
    }
}
