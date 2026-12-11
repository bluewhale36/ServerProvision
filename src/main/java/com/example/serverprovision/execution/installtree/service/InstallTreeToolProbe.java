package com.example.serverprovision.execution.installtree.service;

import com.example.serverprovision.management.os.service.iso.IsoPreparationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 작업 트리를 풀 도구(bsdtar 또는 7z)가 있는가. 앱은 비특권이라 mount 를 쓸 수 없다.
 * 매번 확인한다 — 운영자가 기동 뒤 패키지를 설치해도 재기동 없이 반영된다. 트리 확보와 준비도 판정이 부를 때마다 확인 프로세스가 하나 뜬다.
 */
@Component
@RequiredArgsConstructor
public class InstallTreeToolProbe {

    private final IsoPreparationService isoPreparationService;

    public boolean available() {
        return isoPreparationService.extractionToolAvailable();
    }
}
