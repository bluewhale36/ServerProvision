package com.example.serverprovision.provisioning.setting.controller;

import com.example.serverprovision.provisioning.setting.dto.request.BiosTemplatePickerRequest;
import com.example.serverprovision.provisioning.setting.service.BiosTemplatePickerService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 정의서 폼의 BIOS 세팅 템플릿 조회 창 조각(U12). 창을 열 때와 창 안에서 검색할 때 같은 주소를 받는다.
 * 폼의 지금 값(고른 메인보드, 지정 BIOS 펌웨어)이 주소에 실려 오므로 저장하지 않은 폼에서도 판정할 수 있다.
 */
@Controller
@RequestMapping("/provisioning/setting")
@RequiredArgsConstructor
public class BiosTemplatePickerController {

    private final BiosTemplatePickerService pickerService;

    @GetMapping("/bios-template-picker")
    public String picker(@ModelAttribute("pickerQuery") BiosTemplatePickerRequest query, Model model) {
        model.addAttribute("picker", pickerService.find(query));
        return "fragments/provisioning/bios-template-picker :: picker";
    }
}
