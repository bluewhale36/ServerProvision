package com.example.serverprovision.provisioning.biossetting.exception;

import com.example.serverprovision.global.exception.NotFoundException;

/** 지우려는 BIOS 자료가 이 펌웨어에 없다. 문구는 화면에 나가므로 내부 id 를 싣지 않는다. */
public class BiosMaterialNotFoundException extends NotFoundException {

    public BiosMaterialNotFoundException() {
        super("BIOS 자료를 찾을 수 없습니다.");
    }
}
