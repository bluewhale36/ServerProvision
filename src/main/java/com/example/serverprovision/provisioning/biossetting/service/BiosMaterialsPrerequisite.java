package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.spi.BoardSupportPrerequisite;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** 지원 승인 전제: BIOS 설정 편집기를 열 수 있는 자료(레지스트리와 메뉴 자료 각각 한 벌 이상)가 있어야 한다(S23-2-3). */
@Component
@RequiredArgsConstructor
public class BiosMaterialsPrerequisite implements BoardSupportPrerequisite {

    static final String MISSING = "BIOS 레지스트리와 메뉴 자료가 있어야 지원으로 승인할 수 있습니다.";

    private final BiosRegistryResolver resolver;

    @Override
    public Optional<String> blockReason(BoardModel board) {
        return resolver.available(board) ? Optional.empty() : Optional.of(MISSING);
    }
}
