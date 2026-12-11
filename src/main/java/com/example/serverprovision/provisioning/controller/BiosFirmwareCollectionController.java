package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.execution.collection.dto.request.BiosCollectionServerPickerRequest;
import com.example.serverprovision.execution.collection.dto.request.StartFirmwareCollectionRequest;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionServerPickerResponse;
import com.example.serverprovision.execution.collection.service.BiosCollectionCommandService;
import com.example.serverprovision.execution.collection.service.BiosCollectionQueryService;
import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.global.web.list.ListDateRangeDefaults;
import com.example.serverprovision.provisioning.group.service.GuestServerGroupQueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * BIOS 파일 관리의 펌웨어 칸에서 시작하는 BIOS 자료 수집. 서버를 골라 시작하면 그 서버의 상세로 간다.
 * 등급은 수집 서비스가 판정한다. 이 경로는 BIOS 수정 등급의 경로 가드에서 빠져 있다.
 */
@Controller
@RequiredArgsConstructor
@RequestMapping("/management/bios/{boardId}/bios/{biosId}/collection")
public class BiosFirmwareCollectionController {

    private final BiosCollectionCommandService commandService;
    private final BiosCollectionQueryService queryService;
    private final GuestServerGroupQueryService groupQueryService;
    private final ListDateRangeDefaults rangeDefaults;

    /** 고르기 창에 넣을 조회 조각. 창을 열 때와 다시 검색할 때 같은 조각을 받는다. */
    @GetMapping("/servers")
    public String servers(@PathVariable Long boardId, @PathVariable Long biosId,
                          @ModelAttribute BiosCollectionServerPickerRequest request, Model model) {
        BiosCollectionServerPickerRequest filled = request.withDefaultRange(rangeDefaults.addTo(model));
        BiosCollectionServerPickerResponse picker = queryService.serverPickerOf(boardId, biosId, filled,
                CurrentActor.roles());
        model.addAttribute("picker", picker);
        model.addAttribute("pickerQuery", filled);
        model.addAttribute("groupBadges", groupQueryService.findBadges(picker.serverIds()));
        return "fragments/management/bios/collection-server-picker :: servers";
    }

    @PostMapping
    public String start(@PathVariable Long boardId, @PathVariable Long biosId,
                        @Valid @ModelAttribute StartFirmwareCollectionRequest request) {
        commandService.startFromFirmware(boardId, biosId, request.guestServerId(), CurrentActor.roles(),
                CurrentActor.name());
        return "redirect:/provisioning/server/" + request.guestServerId();
    }
}
