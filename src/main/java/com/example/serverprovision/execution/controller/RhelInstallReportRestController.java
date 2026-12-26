package com.example.serverprovision.execution.controller;

import com.example.serverprovision.execution.dto.request.LinuxInstallCompletionRequest;
import com.example.serverprovision.execution.dto.request.OsInstallErrorReportRequest;
import com.example.serverprovision.execution.dto.response.OsInstallCompletionResponse;
import com.example.serverprovision.execution.engine.rhel.RhelInstallCompletionService;
import com.example.serverprovision.global.security.springsecurity.guest.GuestPrincipal;
import com.example.serverprovision.global.security.springsecurity.guest.web.CurrentGuest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 설치된 RHEL 계열 OS 가 첫 부팅에서 부르는 완료 보고 창구(E4-1-b-5)와, 설치 프로그램이 오류로 멈췄을 때 kickstart 의
 * {@code %onerror} 이 부르는 오류 보고 창구(HF56). 인증과 오류 형식은 Ubuntu · Windows 창구와 같다.
 * <ul>
 *   <li>{@code POST /api/pxe/v1/agent/rhel/complete} — 200 closed / 200 no-op(중복) / 400 검증 / 401 토큰(게스트 체인) / 409 상태</li>
 *   <li>{@code POST /api/pxe/v1/agent/rhel/install-failed} — 200 closed / 200 no-op(같은 사유로 이미 닫힘) / 400 / 401 / 409</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/pxe/v1/agent/rhel")
@RequiredArgsConstructor
public class RhelInstallReportRestController {

    private final RhelInstallCompletionService completionService;

    @PostMapping("/complete")
    public OsInstallCompletionResponse complete(
            @CurrentGuest GuestPrincipal guest,
            @Valid @RequestBody LinuxInstallCompletionRequest request) {
        return completionService.complete(guest, request);
    }

    @PostMapping("/install-failed")
    public OsInstallCompletionResponse installFailed(
            @CurrentGuest GuestPrincipal guest,
            @Valid @RequestBody OsInstallErrorReportRequest request) {
        return completionService.reportInstallerError(guest, request);
    }
}
