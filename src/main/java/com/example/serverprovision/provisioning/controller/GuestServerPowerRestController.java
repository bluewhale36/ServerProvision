package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.execution.service.GuestPowerControlService;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.provisioning.dto.request.PowerResetRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * 게스트 전원 제어 XHR (E1.5) — 화면 경로는 <b>단발</b>이다(발행 + Task 판독 + 직후 상태 1 회, 60초 폴링 없음).
 * 실패도 결과({@code PowerControlResult})라 2xx 로 내려간다 — 4xx 는 게스트 없음(404) · 요청 형식 위반(400) ·
 * 화면이 버튼을 막는 상태의 직접 요청(409)뿐이다. 차단 판정과 BMC 신원 대조는 {@code GuestPowerControlService} 가 한다.
 */
@RestController
@RequestMapping("/provisioning/server/{id}/power")
@RequiredArgsConstructor
public class GuestServerPowerRestController {

    private final GuestPowerControlService guestPowerControlService;

    @GetMapping
    public ResponseEntity<PowerControlResult> state(@PathVariable UUID id) {
        return ResponseEntity.ok(guestPowerControlService.state(id));
    }

    @PostMapping("/reset")
    public ResponseEntity<PowerControlResult> reset(@PathVariable UUID id, @Valid @RequestBody PowerResetRequest request) {
        return ResponseEntity.ok(guestPowerControlService.reset(id, request.resetType()));
    }
}
