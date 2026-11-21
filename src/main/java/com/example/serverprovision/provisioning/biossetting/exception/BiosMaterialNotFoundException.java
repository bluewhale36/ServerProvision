package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.NotFoundException;

/** 이 보드의 BIOS 자료 행이 없다(삭제 대상 · 다른 보드 id 를 붙인 forging). 문구는 화면에 나가므로 내부 id 를 싣지 않는다. */
public class BiosMaterialNotFoundException extends NotFoundException {

    public BiosMaterialNotFoundException(Long boardModelId, Long materialId) {
        super("BIOS 자료를 찾을 수 없습니다.");
    }
}
