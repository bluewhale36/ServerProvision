package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.execution.collection.dto.request.StartBiosCollectionRequest;
import com.example.serverprovision.execution.collection.service.BiosCollectionCommandService;
import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.UUID;

/** 서버 상세에서 시작하는 BIOS 자료 수집. 거절은 예외로 나가고 화면의 안내 창이 사유를 보인다. */
@Controller
@RequiredArgsConstructor
@RequestMapping("/provisioning/server/{id}/bios-collection")
public class BiosCollectionController {

    private final BiosCollectionCommandService commandService;

    @PostMapping
    public String start(@PathVariable UUID id, @Valid @ModelAttribute StartBiosCollectionRequest request) {
        commandService.start(id, request.biosId(), CurrentActor.roles(), CurrentActor.name());
        return "redirect:/provisioning/server/" + id;
    }

    @PostMapping("/{collectionId}/retry")
    public String retry(@PathVariable UUID id, @PathVariable Long collectionId) {
        commandService.retry(id, collectionId, CurrentActor.roles());
        return "redirect:/provisioning/server/" + id;
    }
}
