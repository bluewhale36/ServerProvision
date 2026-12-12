package com.example.serverprovision.provisioning.biossetting.controller;

import com.example.serverprovision.provisioning.biossetting.service.BiosSettingTemplateQueryService;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateAuthoringQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * BIOS 세팅 템플릿의 화면. 쓰기와 판정 미리 보기는 {@link BiosSettingTemplateRestController} 가 맡는다.
 * <ul>
 *   <li>{@code GET /provisioning/bios-setting} 목록</li>
 *   <li>{@code GET /provisioning/bios-setting/new} 메인보드 선택</li>
 *   <li>{@code GET /provisioning/bios-setting/new/{boardModelId}} 기준 펌웨어 선택</li>
 *   <li>{@code GET /provisioning/bios-setting/new/{boardModelId}/firmware/{biosId}} 작성. {@code from} 이 있으면 복제다</li>
 *   <li>{@code GET /provisioning/bios-setting/{id}} 상세, {@code /{id}/edit} 수정, {@code /{id}/copy} 복제의 기준 펌웨어 선택</li>
 * </ul>
 */
@Controller
@RequestMapping("/provisioning/bios-setting")
@RequiredArgsConstructor
public class BiosSettingTemplateController {

    private final BiosSettingTemplateQueryService biosSettingTemplateQueryService;
    private final BiosTemplateAuthoringQueryService biosTemplateAuthoringQueryService;

    @GetMapping
    public String list(Model model) {
        model.addAttribute("templates", biosSettingTemplateQueryService.findAll());
        return "provisioning/bios-setting-list";
    }

    @GetMapping("/new")
    public String boardSelect(Model model) {
        model.addAttribute("boards", biosTemplateAuthoringQueryService.findBoards());
        return "provisioning/bios-setting-board-select";
    }

    @GetMapping("/new/{boardModelId}")
    public String firmwareSelect(@PathVariable("boardModelId") Long boardModelId, Model model) {
        model.addAttribute("select", biosTemplateAuthoringQueryService.firmwareOptions(boardModelId));
        return "provisioning/bios-setting-firmware-select";
    }

    /** 작성 편집 화면. {@code from} 은 복제하는 원본 템플릿이고, 그 값 가운데 고른 펌웨어에 맞는 것을 채운다. */
    @GetMapping("/new/{boardModelId}/firmware/{biosId}")
    public String editor(@PathVariable("boardModelId") Long boardModelId,
                         @PathVariable("biosId") Long biosId,
                         @RequestParam(name = "from", required = false) Long fromTemplateId,
                         Model model) {
        var createView = biosTemplateAuthoringQueryService.createView(boardModelId, biosId, fromTemplateId);
        model.addAttribute("bios", createView.bios());
        model.addAttribute("createView", createView);
        return "provisioning/bios-setting-editor";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable("id") Long id, Model model) {
        model.addAttribute("template", biosSettingTemplateQueryService.findDetail(id));
        return "provisioning/bios-setting-detail";
    }

    /** 수정. 작성과 같은 편집 화면에 템플릿의 이름, 설명, 저장한 값을 채운다. */
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable("id") Long id, Model model) {
        var editView = biosSettingTemplateQueryService.editorViewFor(id);
        model.addAttribute("bios", editView.bios());
        model.addAttribute("editTemplate", editView);
        return "provisioning/bios-setting-editor";
    }

    /** 복제. 원본과 같은 메인보드의 펌웨어에서 새 기준을 고른다. */
    @GetMapping("/{id}/copy")
    public String copyFirmwareSelect(@PathVariable("id") Long id, Model model) {
        model.addAttribute("select", biosTemplateAuthoringQueryService.copyFirmwareOptions(id));
        return "provisioning/bios-setting-firmware-select";
    }
}
